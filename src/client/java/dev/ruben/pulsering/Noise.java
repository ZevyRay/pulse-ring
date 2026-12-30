package dev.ruben.pulsering;

/** 3D gradient (Perlin) noise with three octaves, roughly -1..1. */
final class Noise {
	private Noise() { }

	static float fractal(double x, double y, double z) {
		return (single(1, x, y, z) + 0.5f * single(2, x * 1.5, y * 1.5, z * 1.5) + 0.25f * single(3, x * 2.25, y * 2.25, z * 2.25)) / 1.75f;
	}

	private static float single(int seed, double x, double y, double z) {
		int ix = (int) Math.floor(x), iy = (int) Math.floor(y), iz = (int) Math.floor(z);
		float dx = (float) (x - ix), dy = (float) (y - iy), dz = (float) (z - iz);
		float sx = fade(dx), sy = fade(dy);
		float near = lerp(sy, lerp(sx, corner(seed, ix, iy, iz, dx, dy, dz), corner(seed, ix + 1, iy, iz, dx - 1, dy, dz)),
				lerp(sx, corner(seed, ix, iy + 1, iz, dx, dy - 1, dz), corner(seed, ix + 1, iy + 1, iz, dx - 1, dy - 1, dz)));
		float far = lerp(sy, lerp(sx, corner(seed, ix, iy, iz + 1, dx, dy, dz - 1), corner(seed, ix + 1, iy, iz + 1, dx - 1, dy, dz - 1)),
				lerp(sx, corner(seed, ix, iy + 1, iz + 1, dx, dy - 1, dz - 1), corner(seed, ix + 1, iy + 1, iz + 1, dx - 1, dy - 1, dz - 1)));
		return lerp(fade(dz), near, far) * 0.965f;
	}

	/** Dot product with one of the 12 cube-edge directions, picked by hashing the grid point. */
	private static float corner(int seed, int x, int y, int z, float dx, float dy, float dz) {
		int h = seed * 0x9E3779B9 ^ x * 0x1B873593 ^ y * 0x2C1B3C6D ^ z * 0x165667B1;
		h = (h ^ h >>> 15) * 0x85EBCA6B;
		h = (h ^ h >>> 13) * 0xC2B2AE35;
		h ^= h >>> 16;
		int pick = (h >>> 1) % 12;
		float a = pick < 8 ? dx : dy, b = pick < 4 ? dy : dz;
		return ((pick & 1) == 0 ? a : -a) + ((pick & 2) == 0 ? b : -b);
	}

	private static float fade(float t) {
		return t * t * t * (t * (t * 6 - 15) + 10);
	}

	private static float lerp(float t, float a, float b) {
		return a + (b - a) * t;
	}
}
