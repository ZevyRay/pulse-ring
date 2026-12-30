package dev.ruben.pulsering;

import java.io.IOException;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemoryLayout;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * Listens to the default output device on Windows, with the loopback mode of WASAPI. That is part of Windows, so there is
 * nothing to install. Windows offers it as COM objects: a pointer to a table of functions, called here by their index.
 */
final class WindowsAudio {
	interface Listener {
		/** Called when the device is open. Returns false to stop. */
		boolean opened();

		/** One moment of sound, left and right mixed, in -1..1, at SpectrumAnalyzer.RATE. */
		void sample(float value);

		/** Called after every batch of samples. */
		void batch();
	}

	private static final ValueLayout.OfInt INT = ValueLayout.JAVA_INT;
	private static final ValueLayout.OfLong LONG = ValueLayout.JAVA_LONG;
	private static final java.lang.foreign.AddressLayout POINTER = ValueLayout.ADDRESS;

	private static final String DEVICE_ENUMERATOR = "BCDE0395-E52F-467C-8E3D-C4579291692E";
	private static final String IDEVICE_ENUMERATOR = "A95664D2-9614-4F35-A746-DE8DB63617E6";
	private static final String IAUDIO_CLIENT = "1CB9AD4C-DBFA-4C32-B178-C2F568A703B2";
	private static final String ICAPTURE_CLIENT = "C8ADBD64-E71E-48A0-A4DE-185C395CD317";
	private static final int ALL_CONTEXTS = 23, LOOPBACK = 0x20000, SILENT = 2;
	private static final long BUFFER = 2_000_000; // 200 ms, in units of 100 ns
	private static final long DEVICE_CHECK = TimeUnit.SECONDS.toNanos(1);

	private final Linker linker = Linker.nativeLinker();
	private final Arena arena;
	private final MemorySegment out;
	private final Listener listener;

	private final MethodHandle initialize, uninitialize, create, free;
	private final MethodHandle plain = method(), pointer = method(POINTER), number = method(INT), endpoint = method(INT, INT, POINTER);
	private final MethodHandle activate = method(POINTER, INT, POINTER, POINTER), service = method(POINTER, POINTER);
	private final MethodHandle open = method(INT, INT, LONG, LONG, POINTER, POINTER);
	private final MethodHandle packet = method(POINTER, POINTER, POINTER, POINTER, POINTER);

	private WindowsAudio(Arena arena, Listener listener) {
		this.arena = arena;
		this.listener = listener;
		out = arena.allocate(8, 8);
		SymbolLookup ole = SymbolLookup.libraryLookup("ole32", Arena.global());
		initialize = function(ole, "CoInitializeEx", FunctionDescriptor.of(INT, POINTER, INT));
		uninitialize = function(ole, "CoUninitialize", FunctionDescriptor.ofVoid());
		create = function(ole, "CoCreateInstance", FunctionDescriptor.of(INT, POINTER, POINTER, INT, POINTER, POINTER));
		free = function(ole, "CoTaskMemFree", FunctionDescriptor.ofVoid(POINTER));
	}

	/** Listens until the sound device changes or disappears; call it again to go on with the new one. */
	static void listen(Listener listener) throws IOException, InterruptedException {
		try (Arena arena = Arena.ofConfined()) {
			new WindowsAudio(arena, listener).run();
		} catch (IOException | InterruptedException | RuntimeException | Error e) {
			throw e;
		} catch (Throwable e) {
			throw new IOException(e);
		}
	}

	private void run() throws Throwable {
		check((int) initialize.invoke(MemorySegment.NULL, 0), "CoInitializeEx");

		try {
			check((int) create.invoke(guid(DEVICE_ENUMERATOR), MemorySegment.NULL, ALL_CONTEXTS, guid(IDEVICE_ENUMERATOR), out), "CoCreateInstance");
			MemorySegment devices = object();

			try {
				MemorySegment device = defaultDevice(devices);

				try {
					capture(devices, device);
				} finally {
					release(device);
				}
			} finally {
				release(devices);
			}
		} finally {
			uninitialize.invoke();
		}
	}

	private MemorySegment defaultDevice(MemorySegment devices) throws Throwable {
		check((int) endpoint.invoke(at(devices, 4), devices, 0, 1, out), "GetDefaultAudioEndpoint");
		return object();
	}

	private String id(MemorySegment device) throws Throwable {
		check((int) pointer.invoke(at(device, 5), device, out), "GetId");
		MemorySegment text = out.get(POINTER, 0).reinterpret(Long.MAX_VALUE);
		StringBuilder id = new StringBuilder();

		for (long i = 0; text.get(ValueLayout.JAVA_CHAR, i) != 0; i += 2) {
			id.append(text.get(ValueLayout.JAVA_CHAR, i));
		}

		free.invoke(text);
		return id.toString();
	}

	private void capture(MemorySegment devices, MemorySegment device) throws Throwable {
		check((int) activate.invoke(at(device, 3), device, guid(IAUDIO_CLIENT), ALL_CONTEXTS, MemorySegment.NULL, out), "Activate");
		MemorySegment client = object();

		try {
			check((int) pointer.invoke(at(client, 8), client, out), "GetMixFormat");
			MemorySegment format = out.get(POINTER, 0).reinterpret(40);
			Mixer mixer;

			try {
				mixer = new Mixer(format, listener);
				check((int) open.invoke(at(client, 3), client, 0, LOOPBACK, BUFFER, 0L, format, MemorySegment.NULL), "Initialize");
			} finally {
				free.invoke(format);
			}

			check((int) service.invoke(at(client, 14), client, guid(ICAPTURE_CLIENT), out), "GetService");
			MemorySegment capture = object();

			try {
				check((int) plain.invoke(at(client, 10), client), "Start");

				try {
					if (listener.opened()) read(devices, id(device), capture, mixer);
				} finally {
					int ignored = (int) plain.invoke(at(client, 11), client);
				}
			} finally {
				release(capture);
			}
		} finally {
			release(client);
		}
	}

	private void read(MemorySegment devices, String current, MemorySegment capture, Mixer mixer) throws Throwable {
		MemorySegment data = arena.allocate(POINTER), frames = arena.allocate(INT), flags = arena.allocate(INT);
		long checked = System.nanoTime();

		while (true) {
			Thread.sleep(8);
			boolean any = false;

			while (true) {
				check((int) pointer.invoke(at(capture, 5), capture, frames), "GetNextPacketSize");
				if (frames.get(INT, 0) == 0) break;
				check((int) packet.invoke(at(capture, 3), capture, data, frames, flags, MemorySegment.NULL, MemorySegment.NULL), "GetBuffer");
				int count = frames.get(INT, 0);
				mixer.add(data.get(POINTER, 0), count, (flags.get(INT, 0) & SILENT) != 0);
				check((int) number.invoke(at(capture, 4), capture, count), "ReleaseBuffer");
				any = true;
			}

			if (any) listener.batch();

			// The player may switch from speakers to a headset.
			if (System.nanoTime() - checked > DEVICE_CHECK) {
				checked = System.nanoTime();
				MemorySegment now = defaultDevice(devices);

				try {
					if (!id(now).equals(current)) return;
				} finally {
					release(now);
				}
			}
		}
	}

	/** Turns the format of the sound device into mono samples at SpectrumAnalyzer.RATE. */
	static final class Mixer {
		private final Listener listener;
		private final int channels, bytes, frameBytes, rate;
		private final boolean decimals;
		private double sum;
		private int summed, clock;

		/** @param format a WAVEFORMATEX, or WAVEFORMATEXTENSIBLE when its tag says so */
		Mixer(MemorySegment format, Listener listener) throws IOException {
			this.listener = listener;
			int tag = format.get(ValueLayout.JAVA_SHORT_UNALIGNED, 0) & 0xFFFF;
			channels = format.get(ValueLayout.JAVA_SHORT_UNALIGNED, 2);
			rate = format.get(ValueLayout.JAVA_INT_UNALIGNED, 4);
			frameBytes = format.get(ValueLayout.JAVA_SHORT_UNALIGNED, 12);
			bytes = format.get(ValueLayout.JAVA_SHORT_UNALIGNED, 14) / 8;
			int kind = tag == 0xFFFE ? format.get(ValueLayout.JAVA_INT_UNALIGNED, 24) : tag;
			decimals = kind == 3;
			boolean known = decimals ? bytes == 4 : kind == 1 && bytes >= 2 && bytes <= 4;

			if (!known || channels < 1 || rate < 8000 || frameBytes < channels * bytes) {
				throw new IOException("unknown sound format " + kind + "/" + bytes * 8 + " bit");
			}
		}

		void add(MemorySegment data, int frames, boolean silent) {
			MemorySegment sound = data.reinterpret((long) frames * frameBytes);

			for (int i = 0; i < frames; i++) {
				long at = (long) i * frameBytes;
				float value = 0;
				if (!silent) value = channels == 1 ? read(sound, at) : (read(sound, at) + read(sound, at + bytes)) / 2;
				sum += value;
				summed++;
				clock += SpectrumAnalyzer.RATE;

				// Average when the device is faster than the analyzer, repeat when it is slower.
				while (clock >= rate) {
					clock -= rate;
					listener.sample((float) (sum / summed));

					if (clock < rate) {
						sum = 0;
						summed = 0;
					}
				}
			}
		}

		private float read(MemorySegment sound, long at) {
			if (decimals) {
				float value = sound.get(ValueLayout.JAVA_FLOAT_UNALIGNED, at);
				return Float.isFinite(value) ? value : 0;
			}

			// The top 16 bits are plenty.
			return sound.get(ValueLayout.JAVA_SHORT_UNALIGNED, at + bytes - 2) / 32768f;
		}
	}

	private MethodHandle function(SymbolLookup library, String name, FunctionDescriptor type) {
		return linker.downcallHandle(library.find(name).orElseThrow(() -> new UnsatisfiedLinkError(name)), type);
	}

	/** A COM method: returns a result code and takes the object itself first. */
	private MethodHandle method(MemoryLayout... arguments) {
		return linker.downcallHandle(FunctionDescriptor.of(INT, arguments).insertArgumentLayouts(0, POINTER));
	}

	/** Function number index in the table of this object. */
	private static MemorySegment at(MemorySegment object, int index) {
		return object.reinterpret(POINTER.byteSize()).get(POINTER, 0).reinterpret((index + 1) * POINTER.byteSize()).getAtIndex(POINTER, index);
	}

	private MemorySegment object() {
		return out.get(POINTER, 0);
	}

	private void release(MemorySegment object) throws Throwable {
		int ignored = (int) plain.invoke(at(object, 2), object);
	}

	private MemorySegment guid(String text) {
		UUID id = UUID.fromString(text);
		MemorySegment guid = arena.allocate(16, 8);
		guid.set(INT, 0, (int) (id.getMostSignificantBits() >>> 32));
		guid.set(ValueLayout.JAVA_SHORT, 4, (short) (id.getMostSignificantBits() >>> 16));
		guid.set(ValueLayout.JAVA_SHORT, 6, (short) id.getMostSignificantBits());

		for (int i = 0; i < 8; i++) {
			guid.set(ValueLayout.JAVA_BYTE, 8 + i, (byte) (id.getLeastSignificantBits() >>> 56 - 8 * i));
		}

		return guid;
	}

	private static void check(int result, String what) throws IOException {
		if (result < 0) throw new IOException(what + " failed: 0x" + Integer.toHexString(result));
	}
}
