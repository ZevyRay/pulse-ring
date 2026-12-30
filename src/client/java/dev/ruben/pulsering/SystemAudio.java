package dev.ruben.pulsering;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/**
 * Listens to whatever the default output device is playing. Linux: PipeWire or PulseAudio. Windows: WASAPI.
 * Audio is only analysed in memory; it is never saved or sent anywhere.
 */
public final class SystemAudio {
	private static final String RATE = Integer.toString(SpectrumAnalyzer.RATE);
	private static final List<List<String>> COMMANDS = List.of(
			List.of("parec", "--device=@DEFAULT_MONITOR@", "--format=s16le", "--rate=" + RATE, "--channels=2",
					"--latency-msec=20", "--client-name=Pulse Ring"),
			List.of("pw-record", "-P", "{ stream.capture.sink=true }", "--raw", "--format=s16", "--rate=" + RATE,
					"--channels=2", "--latency=20ms", "-"));
	private static final long STALE_NANOS = TimeUnit.MILLISECONDS.toNanos(250);

	private final SpectrumAnalyzer analyzer = new SpectrumAnalyzer();
	private Thread thread;
	private Process process;
	private volatile long lastData;
	private volatile String status = "stopped";

	public SystemAudio() {
		Runtime.getRuntime().addShutdownHook(new Thread(this::stop, "Pulse Ring shutdown"));
	}

	public String status() {
		return status;
	}

	/** Latest spectrum, or silence when the audio server has stopped sending data. */
	public SpectrumAnalyzer.Frame frame() {
		return System.nanoTime() - lastData > STALE_NANOS ? SpectrumAnalyzer.Frame.SILENT : analyzer.frame();
	}

	public synchronized void start() {
		if (thread != null) return;

		status = "waiting for sound";
		thread = new Thread(this::run, "Pulse Ring audio");
		thread.setDaemon(true);
		thread.start();
	}

	public synchronized void stop() {
		if (thread != null) thread.interrupt();
		if (process != null) process.destroy();
		thread = null;
		process = null;
		status = "stopped";
	}

	/** Registers the child process, unless this thread was stopped in the meantime. */
	private synchronized boolean adopt(Process started) {
		if (thread != Thread.currentThread()) {
			started.destroy();
			return false;
		}

		process = started;
		return true;
	}

	private synchronized boolean setStatus(String text) {
		if (thread != Thread.currentThread()) return false;
		status = text;
		return true;
	}

	private void run() {
		String system = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
		if (system.contains("windows")) runWindows();
		else if (system.contains("mac")) setStatus("not supported on macOS yet");
		else runLinux();
	}

	private void runWindows() {
		WindowsAudio.Listener listener = new WindowsAudio.Listener() {
			@Override
			public boolean opened() {
				return setStatus("listening with WASAPI");
			}

			@Override
			public void sample(float value) {
				analyzer.push(value);
			}

			@Override
			public void batch() {
				lastData = System.nanoTime();
			}
		};

		while (true) {
			try {
				WindowsAudio.listen(listener);
			} catch (InterruptedException e) {
				return;
			} catch (IOException | RuntimeException | LinkageError e) {
				// No sound device, or it was unplugged: try again soon.
				if (!setStatus("no audio: " + e.getMessage())) return;
			}

			try {
				Thread.sleep(500);
			} catch (InterruptedException e) {
				return;
			}
		}
	}

	private void runLinux() {
		int attempt = 0;

		while (true) {
			List<String> command = COMMANDS.get(attempt++ % COMMANDS.size());
			boolean gotData = false;

			try {
				Process p = new ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.DISCARD).start();
				if (!adopt(p)) return;
				gotData = read(p.getInputStream(), command.getFirst());
				p.destroy();
			} catch (IOException e) {
				// Not installed, or the stream was closed: try the other tool below.
			}

			if (gotData) attempt--; // This tool works, so reconnect with the same one.
			else if (!setStatus("no audio: could not record with parec or pw-record (is PipeWire running?)")) return;

			try {
				Thread.sleep(1000);
			} catch (InterruptedException e) {
				return;
			}
		}
	}

	private boolean read(InputStream in, String tool) throws IOException {
		byte[] buffer = new byte[2048];
		boolean gotData = false;
		int kept = 0, n;

		while ((n = in.read(buffer, kept, buffer.length - kept)) > 0) {
			if (!gotData) {
				gotData = true;
				if (!setStatus("listening with " + tool)) return true;
			}

			int available = kept + n;
			int whole = available & ~3; // 2 channels x 16 bit

			for (int i = 0; i < whole; i += 4) {
				int left = (short) ((buffer[i] & 0xFF) | buffer[i + 1] << 8);
				int right = (short) ((buffer[i + 2] & 0xFF) | buffer[i + 3] << 8);
				analyzer.push((left + right) / 65536f);
			}

			kept = available - whole;
			System.arraycopy(buffer, whole, buffer, 0, kept);
			lastData = System.nanoTime();
		}

		return gotData;
	}
}
