package dev.ruben.pulsering;

/** Turns a stream of mono samples into smoothed-gain frequency bands (0..1). No Minecraft code in here. */
public final class SpectrumAnalyzer {
	public static final int RATE = 48_000;
	public static final int BANDS = 48;
	private static final int SIZE = 2048;
	private static final int HOP = 512;
	private static final double LOW_HZ = 40, HIGH_HZ = 12_000;
	private static final float SILENCE = 1e-4f;

	/** Immutable result: safe to hand from the audio thread to the render thread. */
	public record Frame(float[] bands, float bass, float loudness) {
		public static final Frame SILENT = new Frame(new float[BANDS], 0, 0);
	}

	private final float[] history = new float[SIZE];
	private final float[] window = new float[SIZE];
	private final float[] re = new float[SIZE];
	private final float[] im = new float[SIZE];
	private int write, sinceLast;
	private float peak = SILENCE, loudestRms = SILENCE;
	private volatile Frame frame = Frame.SILENT;

	public SpectrumAnalyzer() {
		for (int i = 0; i < SIZE; i++) {
			window[i] = (float) (0.5 - 0.5 * Math.cos(2 * Math.PI * i / (SIZE - 1)));
		}
	}

	public Frame frame() {
		return frame;
	}

	public void silence() {
		frame = Frame.SILENT;
	}

	public void push(float sample) {
		history[write] = sample;
		write = (write + 1) & (SIZE - 1);

		if (++sinceLast >= HOP) {
			sinceLast = 0;
			analyze();
		}
	}

	private void analyze() {
		double power = 0;

		for (int i = 0; i < SIZE; i++) {
			power += history[i] * history[i];
			re[i] = history[(write + i) & (SIZE - 1)] * window[i];
			im[i] = 0;
		}

		fft(re, im);

		float[] raw = new float[BANDS];
		float max = 0;

		for (int b = 0; b < BANDS; b++) {
			double from = hz(b) * SIZE / RATE;
			double to = hz(b + 1) * SIZE / RATE;
			float best = Math.max(magnitude(from), magnitude((from + to) / 2));

			for (int k = (int) Math.ceil(from); k < to; k++) {
				best = Math.max(best, magnitude(k));
			}

			// Music has far less energy up high, so lift the treble a bit.
			raw[b] = best * (float) Math.sqrt(hz(b) / LOW_HZ);
			max = Math.max(max, raw[b]);
		}

		// Automatic gain: jump to new peaks, forget them over several seconds. Works at any volume.
		peak = Math.max(SILENCE, Math.max(max, peak * 0.998f));
		float rms = (float) Math.sqrt(power / SIZE);
		loudestRms = Math.max(SILENCE, Math.max(rms, loudestRms * 0.999f));

		if (max < SILENCE) {
			frame = Frame.SILENT;
			return;
		}

		float[] bands = new float[BANDS];
		float bass = 0;
		int bassBands = 0;

		for (int b = 0; b < BANDS; b++) {
			// 36 dB below the recent peak counts as nothing.
			double db = 20 * Math.log10(Math.max(raw[b], 1e-9f) / peak);
			double v = Math.clamp(1 + db / 36, 0, 1);
			bands[b] = (float) (v * v);

			if (hz(b) < 150) {
				bass += bands[b];
				bassBands++;
			}
		}

		frame = new Frame(bands, bass / bassBands, rms / loudestRms);
	}

	private static double hz(int band) {
		return LOW_HZ * Math.pow(HIGH_HZ / LOW_HZ, band / (double) BANDS);
	}

	/** Magnitude at a fractional FFT bin; a full-scale sine is about 1. */
	private float magnitude(double bin) {
		int k = (int) bin;
		float t = (float) (bin - k);
		return (1 - t) * magnitude(k) + t * magnitude(k + 1);
	}

	private float magnitude(int k) {
		return (float) Math.hypot(re[k], im[k]) * 4 / SIZE;
	}

	/** In-place radix-2 FFT. */
	private static void fft(float[] re, float[] im) {
		int n = re.length;

		for (int i = 1, j = 0; i < n; i++) {
			int bit = n >> 1;

			for (; (j & bit) != 0; bit >>= 1) {
				j ^= bit;
			}

			j ^= bit;

			if (i < j) {
				float t = re[i];
				re[i] = re[j];
				re[j] = t;
				t = im[i];
				im[i] = im[j];
				im[j] = t;
			}
		}

		for (int len = 2; len <= n; len <<= 1) {
			double angle = -2 * Math.PI / len;

			for (int k = 0; k < len / 2; k++) {
				float wr = (float) Math.cos(angle * k), wi = (float) Math.sin(angle * k);

				for (int i = k; i < n; i += len) {
					int o = i + len / 2;
					float xr = re[o] * wr - im[o] * wi;
					float xi = re[o] * wi + im[o] * wr;
					re[o] = re[i] - xr;
					im[o] = im[i] - xi;
					re[i] += xr;
					im[i] += xi;
				}
			}
		}
	}
}
