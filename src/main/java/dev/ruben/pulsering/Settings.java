package dev.ruben.pulsering;

import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Properties;

/** All options of one orb. Every projector has its own. Stored and sent as text with one key=value per line. */
public final class Settings {
	/** A number the player can change, from the menu. */
	public static final class Option {
		public final String key, label;
		public final float min, max, standard, step;
		private float value;

		private Option(String key, String label, float min, float max, float standard, float step) {
			this.key = key;
			this.label = label;
			this.min = min;
			this.max = max;
			this.standard = standard;
			this.step = step;
			this.value = standard;
		}

		public float get() {
			return value;
		}

		public void set(float wanted) {
			if (Float.isFinite(wanted)) value = Math.clamp(Math.round(wanted / step) * step, min, max);
		}

		@Override
		public String toString() {
			return label + ": " + (step >= 1 ? Integer.toString(Math.round(value)) : String.format(Locale.ROOT, "%.2f", value));
		}
	}

	public record Palette(String name, int colorA, int colorB) { }

	public static final List<Palette> PALETTES = List.of(
			new Palette("Neon", 0x22D3EE, 0xD946EF),
			new Palette("White", 0xFFFFFF, 0xFFFFFF),
			new Palette("Ice", 0xE0F7FF, 0x3B82F6),
			new Palette("Fire", 0xFDE047, 0xEF4444),
			new Palette("Toxic", 0xBEF264, 0x10B981),
			new Palette("Sunset", 0xFB923C, 0xDB2777),
			new Palette("Void", 0xA855F7, 0x312E81));

	public final List<Option> options = new ArrayList<>();

	public final Option size = add("size", "Size", 0.5f, 16, 2, 0.1f);
	public final Option dots = add("dots", "Dots per side", 40, 322, 160, 1);
	public final Option dotSize = add("dotsize", "Dot size", 0.3f, 3, 1, 0.05f);
	public final Option glow = add("glow", "Glow", 0, 3, 1, 0.05f);
	public final Option opacity = add("opacity", "Opacity", 0.05f, 1, 1, 0.05f);
	public final Option sensitivity = add("sensitivity", "Sensitivity", 0.2f, 3, 1, 0.05f);
	public final Option bassFocus = add("bass", "Bass focus", 0, 1, 0.4f, 0.05f);
	public final Option growth = add("growth", "Growth", 0, 0.6f, 0.25f, 0.01f);
	public final Option chaos = add("chaos", "Chaos", 0, 2.5f, 1, 0.05f);
	public final Option speed = add("speed", "Flow speed", 0, 4, 1, 0.05f);
	public final Option snap = add("snap", "Snappiness", 0.3f, 3, 1, 0.05f);
	public final Option spin = add("spin", "Ball spin", 0, 4, 1, 0.05f);
	public final Option ripple = add("ripple", "Ball ripples", 0, 3, 1, 0.05f);
	public final Option rainbow = add("rainbow", "Rainbow speed", 0, 3, 0, 0.05f);
	// Position in blocks, measured from the middle of the projector.
	public final Option offsetX = add("offsetx", "West / east", -16, 16, 0, 0.1f);
	public final Option offsetY = add("offsety", "Height", -16, 16, 0, 0.1f);
	public final Option offsetZ = add("offsetz", "North / south", -16, 16, 0, 0.1f);
	public final Option rotation = add("rotation", "Ring rotation", 0, 360, 0, 1);

	public boolean ball;
	public boolean facePlayer;
	public int colorA, colorB;

	private final float standardHeight;

	/** @param standardHeight how high the orb floats above the middle of the block until the player changes it */
	public Settings(float standardHeight) {
		this.standardHeight = standardHeight;
		reset();
	}

	/** Takes over every valid value in the text and leaves the rest alone, so bad or hostile input can do no harm. */
	public void load(String text) {
		Properties p = new Properties();

		try {
			p.load(new StringReader(text));
		} catch (IOException | IllegalArgumentException e) {
			return;
		}

		for (Option option : options) {
			String value = p.getProperty(option.key);
			// Before version 2 the dots were always see-through, which caused the water bug.
			if (value == null || option == opacity && !p.containsKey("version")) continue;

			try {
				option.set(Float.parseFloat(value));
			} catch (NumberFormatException e) {
				// Keep the current value.
			}
		}

		if (p.containsKey("ball")) ball = Boolean.parseBoolean(p.getProperty("ball"));
		if (p.containsKey("facePlayer")) facePlayer = Boolean.parseBoolean(p.getProperty("facePlayer"));
		colorA = color(p.getProperty("colorA"), colorA);
		colorB = color(p.getProperty("colorB"), colorB);
	}

	public String save() {
		StringBuilder text = new StringBuilder("version=2\n");
		options.forEach(option -> text.append(option.key).append('=').append(option.value).append('\n'));
		return text.append("ball=").append(ball).append("\nfacePlayer=").append(facePlayer)
				.append("\ncolorA=").append(String.format(Locale.ROOT, "%06X", colorA))
				.append("\ncolorB=").append(String.format(Locale.ROOT, "%06X", colorB)).append('\n').toString();
	}

	private static int color(String hex, int otherwise) {
		return hex != null && hex.matches("[0-9a-fA-F]{6}") ? Integer.parseInt(hex, 16) : otherwise;
	}

	private Option add(String key, String label, float min, float max, float standard, float step) {
		Option option = new Option(key, label, min, max, standard, step);
		options.add(option);
		return option;
	}

	public void reset() {
		options.forEach(option -> option.value = option.standard);
		centre();
		ball = true;
		facePlayer = false;
		use(PALETTES.getFirst());
	}

	/** Puts the orb straight above the projector. */
	public void centre() {
		offsetX.value = 0;
		offsetY.value = standardHeight;
		offsetZ.value = 0;
	}

	public void use(Palette palette) {
		colorA = palette.colorA();
		colorB = palette.colorB();
	}

	/** Index in PALETTES, or -1 for custom colours. */
	public int palette() {
		for (int i = 0; i < PALETTES.size(); i++) {
			if (PALETTES.get(i).colorA() == colorA && PALETTES.get(i).colorB() == colorB) return i;
		}

		return -1;
	}
}
