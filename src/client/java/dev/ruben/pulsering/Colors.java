package dev.ruben.pulsering;

/** Small RGB / hue helpers. */
final class Colors {
	private Colors() { }

	static int mix(int a, int b, float t) {
		int r = Math.round((a >> 16 & 255) * (1 - t) + (b >> 16 & 255) * t);
		int g = Math.round((a >> 8 & 255) * (1 - t) + (b >> 8 & 255) * t);
		int bl = Math.round((a & 255) * (1 - t) + (b & 255) * t);
		return r << 16 | g << 8 | bl;
	}

	static int argb(int rgb, float alpha) {
		return Math.round(Math.clamp(alpha, 0, 1) * 255) << 24 | rgb & 0xFFFFFF;
	}

	/** Hue in 0..1. */
	static float hue(int rgb) {
		int r = rgb >> 16 & 255, g = rgb >> 8 & 255, b = rgb & 255;
		int max = Math.max(r, Math.max(g, b)), min = Math.min(r, Math.min(g, b));
		if (max == min) return 0;
		float range = max - min;
		float h = max == r ? (g - b) / range : max == g ? 2 + (b - r) / range : 4 + (r - g) / range;
		return wrap(h / 6);
	}

	/** Same brightness and saturation with another hue. Greys become vivid when vivid is set, since they have no hue. */
	static int withHue(int rgb, float hue, boolean vivid) {
		int r = rgb >> 16 & 255, g = rgb >> 8 & 255, b = rgb & 255;
		float max = Math.max(r, Math.max(g, b)), min = Math.min(r, Math.min(g, b));
		if (vivid && max - min < 1) {
			max = 255;
			min = 40;
		}

		float h = wrap(hue) * 6;
		return channel(h + 2, max, min) << 16 | channel(h, max, min) << 8 | channel(h - 2, max, min);
	}

	private static int channel(float h, float max, float min) {
		float at = ((h % 6) + 6) % 6;
		float level = Math.clamp(at < 3 ? at : 4 - at, 0, 1);
		return Math.round(min + (max - min) * level);
	}

	private static float wrap(float v) {
		return v - (float) Math.floor(v);
	}
}
