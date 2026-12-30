package dev.ruben.pulsering;

/**
 * Works out where every dot goes. No Minecraft code in here.
 *
 * <p>Ring: a flat grid of dots, bent by flowing noise and projected onto a sphere, so most dots gather on its rim. This
 * placement is ported from the particle shader of Konsl's spicetify-visualizer (MIT, see
 * LICENSE_spicetify-visualizer.txt).
 *
 * <p>Ball: the same idea in real 3D. Dots spread over a ball are bent by three noise fields, which pulls them into folds
 * and ripples that you can walk around.
 */
public final class OrbShape {
	/** Receives a square dot. The orb fits in a -0.5..0.5 box. Ring: x = right, y = up, z = towards the viewer. Ball: world axes. */
	@FunctionalInterface
	public interface Output {
		void dot(float x, float y, float z, float half, int argb);
	}

	private static final float GRID = 0.9f;
	private static final float NOISE_AMPLITUDE = 0.32f * GRID;
	private static final float TAU = (float) (2 * Math.PI);
	/** Noise is smooth, so it is computed on a coarse grid and interpolated for every dot. */
	private static final int CELLS = 80, BALL_COLUMNS = 64, BALL_ROWS = 32;
	/** One in this many dots gets a large faint square; together they form the soft glow. */
	private static final int GLOW_EVERY = 11;
	private static final int SHADES = 64;

	private final Settings settings;
	private final float[] ringNoise = new float[(CELLS + 1) * (CELLS + 1)];
	private final float[][] ballNoise = new float[3][(BALL_COLUMNS + 1) * (BALL_ROWS + 1)];
	private final int[] shades = new int[SHADES];

	private int side, count;
	private float[] x = {}, y = {}, z = {}, glow = {};
	private int[] color = {};
	// Resting place of every dot on the ball, and where that is in the noise grid.
	private float[] restX = {}, restY = {}, restZ = {}, gridU = {}, gridV = {};

	private float loudness, half;
	// A random start, so several orbs do not move in step.
	private double flow = Math.random() * 100, spin, hueShift;

	public OrbShape(Settings settings) {
		this.settings = settings;
	}

	/** Moves everything along. Call once per frame. (viewX, viewY, viewZ) points from the orb to the camera, length 1. */
	public void update(SpectrumAnalyzer.Frame target, float seconds, float viewX, float viewY, float viewZ) {
		float dt = Math.clamp(seconds, 0, 0.1f);
		float bass = settings.bassFocus.get();
		float wanted = Math.min(1, settings.sensitivity.get() * ((1 - bass) * target.loudness() + bass * target.bass()));
		float follow = (wanted > loudness ? 22 : 7) * settings.snap.get();
		loudness += (wanted - loudness) * (1 - (float) Math.exp(-follow * dt));
		flow += (0.5 + loudness) * 0.75 * settings.speed.get() * dt;
		spin = (spin + (0.12 + 0.5 * loudness) * settings.spin.get() * dt) % TAU;
		hueShift = (hueShift + 0.1 * settings.rainbow.get() * dt) % 1;

		resize(Math.round(settings.dots.get()));
		half = 0.5f * 0.62f * GRID / side * settings.dotSize.get();
		int a = settings.colorA, b = settings.colorB;

		if (settings.rainbow.get() > 0) {
			a = Colors.withHue(a, Colors.hue(a) + (float) hueShift, true);
			b = Colors.withHue(b, Colors.hue(b) + (float) hueShift, true);
		}

		for (int i = 0; i < SHADES; i++) {
			shades[i] = Colors.mix(a, b, i / (SHADES - 1f));
		}

		if (settings.ball) ball(viewX, viewY, viewZ);
		else ring();
	}

	public void dots(Output out) {
		float alpha = settings.opacity.get();

		for (int i = 0; i < count; i++) {
			out.dot(x[i], y[i], z[i], half, Colors.argb(color[i], alpha));
		}
	}

	public void glow(Output out) {
		// More dots means more glow squares, so make each one fainter.
		float alpha = 0.045f * settings.glow.get() * settings.opacity.get() * Math.min(4, 25_600f / count);

		for (int i = 0; i < count; i += GLOW_EVERY) {
			if (glow[i] > 0) out.dot(x[i], y[i], z[i], 0.011f, Colors.argb(color[i], alpha * glow[i]));
		}
	}

	private void resize(int wanted) {
		if (wanted == side) return;
		side = wanted;
		count = side * side;
		x = new float[count];
		y = new float[count];
		z = new float[count];
		glow = new float[count];
		color = new int[count];
		restX = new float[count];
		restY = new float[count];
		restZ = new float[count];
		gridU = new float[count];
		gridV = new float[count];
		double golden = Math.PI * (3 - Math.sqrt(5));

		for (int i = 0; i < count; i++) {
			// A golden-angle spiral spreads dots evenly over a ball.
			double height = 1 - 2 * (i + 0.5) / count;
			double around = Math.sqrt(1 - height * height);
			double angle = i * golden % TAU;
			restX[i] = (float) (around * Math.cos(angle));
			restY[i] = (float) height;
			restZ[i] = (float) (around * Math.sin(angle));
			gridU[i] = (float) (angle / TAU);
			gridV[i] = (float) (Math.acos(height) / Math.PI);
		}
	}

	private float radius() {
		return 0.5f * GRID * (1 - settings.growth.get() * (1 - loudness));
	}

	private void ring() {
		float amplitude = NOISE_AMPLITUDE * settings.chaos.get();

		for (int row = 0; row <= CELLS; row++) {
			for (int column = 0; column <= CELLS; column++) {
				ringNoise[row * (CELLS + 1) + column] = Noise.fractal(4.0 * column / CELLS, 4.0 * row / CELLS, flow) * amplitude;
			}
		}

		float radius = 2 * radius();
		float feather = (loudness + 3) * (loudness + 3) * (45f / 1568);

		for (int row = 0, i = 0; row < side; row++) {
			for (int column = 0; column < side; column++, i++) {
				float u = (column + 0.5f) / side, v = (row + 0.5f) / side;
				float n = sample(ringNoise, CELLS, CELLS, u, v);
				float px = (u - 0.5f) * GRID + n;
				float py = (v - 0.5f) * GRID + n;
				float pz = (n + 0.5f * amplitude) * loudness * 0.4f;

				// Dots near the middle are pushed all the way to the sphere, dots further out less and less.
				float distance = Math.max(1e-5f, (float) Math.sqrt(px * px + py * py + pz * pz));
				float inside = Math.min(radius, distance);
				float strength = 1 - Math.clamp((inside - radius + feather) / feather, 0, 1);
				float scale = 0.5f * (inside + strength * (radius - inside)) / distance;
				x[i] = px * scale;
				y[i] = -py * scale;
				// Tiny steps towards the viewer, so overlapping dots never flicker.
				z[i] = 0.01f * i / count;
				color[i] = shade(0.5f - 0.75f * (x[i] + y[i]));
				// Only the crowded rim glows; on loose dots you would see the separate squares.
				glow[i] = Math.clamp((2 * (float) Math.sqrt(x[i] * x[i] + y[i] * y[i]) / radius - 0.8f) / 0.2f, 0, 1);
			}
		}
	}

	private void ball(float viewX, float viewY, float viewZ) {
		for (int row = 0; row <= BALL_ROWS; row++) {
			double polar = Math.PI * row / BALL_ROWS;

			for (int column = 0; column <= BALL_COLUMNS; column++) {
				// The last column repeats the first, so there is no seam.
				double angle = 2 * Math.PI * (column % BALL_COLUMNS) / BALL_COLUMNS;
				double nx = 1.7 * Math.sin(polar) * Math.cos(angle), ny = 1.7 * Math.cos(polar), nz = 1.7 * Math.sin(polar) * Math.sin(angle);
				int at = row * (BALL_COLUMNS + 1) + column;
				ballNoise[0][at] = Noise.fractal(nx + flow * 0.6, ny + 10.3, nz);
				ballNoise[1][at] = Noise.fractal(nx + 31.7, ny + flow * 0.6, nz + 5.9);
				ballNoise[2][at] = Noise.fractal(nx, ny + 47.1, nz + flow * 0.6 + 20.2);
			}
		}

		float bend = settings.chaos.get() * (0.55f + 0.55f * loudness);
		float ripple = settings.ripple.get() * (0.10f + 0.45f * loudness);
		float radius = radius();
		float turnCos = (float) Math.cos(spin), turnSin = (float) Math.sin(spin);
		float tiltCos = (float) Math.cos(0.35), tiltSin = (float) Math.sin(0.35);

		for (int i = 0; i < count; i++) {
			float px = restX[i] + bend * sample(ballNoise[0], BALL_COLUMNS, BALL_ROWS, gridU[i], gridV[i]);
			float py = restY[i] + bend * sample(ballNoise[1], BALL_COLUMNS, BALL_ROWS, gridU[i], gridV[i]);
			float pz = restZ[i] + bend * sample(ballNoise[2], BALL_COLUMNS, BALL_ROWS, gridU[i], gridV[i]);
			float length = Math.max(1e-4f, (float) Math.sqrt(px * px + py * py + pz * pz));
			// Bent outwards = a bump, bent inwards = a dent.
			float r = radius * Math.clamp(1 + ripple * (length - 1), 0.3f, 0.5f / radius) / length;
			px *= r;
			py *= r;
			pz *= r;

			// Spin around a slightly tilted axis.
			float sx = px * turnCos + pz * turnSin, sz = pz * turnCos - px * turnSin;
			x[i] = sx * tiltCos - py * tiltSin;
			y[i] = sx * tiltSin + py * tiltCos;
			z[i] = sz;

			// -1 = back of the ball, 0 = its outline, 1 = front. The back is darker, for depth.
			float facing = (x[i] * viewX + y[i] * viewY + z[i] * viewZ) / Math.max(1e-4f, r * length);
			color[i] = Colors.mix(0, shade(0.5f - 0.9f * y[i] - 0.4f * x[i]), Math.clamp(0.75f + 0.45f * facing, 0.35f, 1));
			glow[i] = Math.clamp(1 - Math.abs(facing) / 0.35f, 0, 1);
		}
	}

	private int shade(float t) {
		return shades[Math.clamp(Math.round(t * (SHADES - 1)), 0, SHADES - 1)];
	}

	/** Smoothly reads a (columns + 1) x (rows + 1) grid at u, v in 0..1. */
	private static float sample(float[] grid, int columns, int rows, float u, float v) {
		float gx = u * columns, gy = v * rows;
		int ix = Math.min((int) gx, columns - 1), iy = Math.min((int) gy, rows - 1);
		float tx = gx - ix, ty = gy - iy;
		int i = iy * (columns + 1) + ix, below = i + columns + 1;
		float top = grid[i] + (grid[i + 1] - grid[i]) * tx;
		float bottom = grid[below] + (grid[below + 1] - grid[below]) * tx;
		return top + (bottom - top) * ty;
	}
}
