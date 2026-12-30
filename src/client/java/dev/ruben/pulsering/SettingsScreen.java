package dev.ruben.pulsering;

import java.util.function.Consumer;
import java.util.function.Supplier;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

/** The menu of one projector: a narrow panel on the left, so you see the orb change while you drag. */
final class SettingsScreen extends Screen {
	private static final int LEFT = 8, WIDTH = 168, ROW = 21;
	private static final String[] PAGES = {"Look", "Motion", "Colour", "Place"};

	private final ProjectorBlockEntity projector;
	private final Clipboard clipboard;
	private final SystemAudio audio;
	private final Settings settings;
	private int page;
	private int row;

	SettingsScreen(ProjectorBlockEntity projector, Clipboard clipboard, SystemAudio audio) {
		super(Component.literal("Pulse Ring"));
		this.projector = projector;
		this.clipboard = clipboard;
		this.audio = audio;
		this.settings = projector.settings;
	}

	@Override
	protected void init() {
		row = 0;

		for (int i = 0; i < PAGES.length; i++) {
			int target = i;
			Button tab = quarter(i, 6, PAGES[i], () -> {
				page = target;
				rebuildWidgets();
			});
			tab.active = i != page;
		}

		switch (page) {
			case 0 -> {
				toggle(() -> "Shape: " + (settings.ball ? "3D ball" : "2D ring"), () -> settings.ball = !settings.ball);
				sliders(settings.size, settings.dots, settings.dotSize, settings.glow, settings.opacity);
				label("Sound: " + audio.status());
			}
			case 1 -> sliders(settings.sensitivity, settings.bassFocus, settings.growth, settings.chaos, settings.speed, settings.snap,
					settings.spin, settings.ripple);
			case 2 -> {
				toggle(() -> "Palette: " + (settings.palette() < 0 ? "custom" : Settings.PALETTES.get(settings.palette()).name()), () -> {
					settings.use(Settings.PALETTES.get((settings.palette() + 1) % Settings.PALETTES.size()));
					rebuildWidgets();
				});
				hue("Colour 1", settings.colorA, color -> settings.colorA = color);
				hue("Colour 2", settings.colorB, color -> settings.colorB = color);
				sliders(settings.rainbow);
			}
			default -> {
				sliders(settings.offsetY, settings.offsetX, settings.offsetZ);
				toggle(() -> "Centre above block", () -> {
					settings.centre();
					rebuildWidgets();
				});
				toggle(() -> "2D ring faces: " + (settings.facePlayer ? "always you" : "fixed"), () -> settings.facePlayer = !settings.facePlayer);
				sliders(settings.rotation);
			}
		}

		int bottom = height - 26;
		quarter(0, bottom, "Copy", () -> clipboard.copy(settings));
		quarter(1, bottom, "Paste", () -> {
			clipboard.paste(settings);
			rebuildWidgets();
		});
		quarter(2, bottom, "Reset", () -> {
			settings.reset();
			rebuildWidgets();
		});
		quarter(3, bottom, "Done", this::onClose);
	}

	private Button quarter(int index, int y, String text, Runnable action) {
		return addRenderableWidget(Button.builder(Component.literal(text), button -> action.run())
				.bounds(LEFT + index * 43, y, 39, 20).build());
	}

	private int nextY() {
		return 30 + ROW * row++;
	}

	private void toggle(Supplier<String> text, Runnable action) {
		addRenderableWidget(Button.builder(Component.literal(text.get()), button -> {
			action.run();
			button.setMessage(Component.literal(text.get()));
		}).bounds(LEFT, nextY(), WIDTH, 20).build());
	}

	private void label(String text) {
		Button label = addRenderableWidget(Button.builder(Component.literal(text), button -> { }).bounds(LEFT, nextY(), WIDTH, 20).build());
		label.active = false;
	}

	private void sliders(Settings.Option... options) {
		for (Settings.Option option : options) {
			addRenderableWidget(new Slider(nextY(), (option.get() - option.min) / (option.max - option.min),
					at -> option.set((float) (option.min + at * (option.max - option.min))), at -> option.toString()));
		}
	}

	private void hue(String label, int color, Consumer<Integer> setter) {
		addRenderableWidget(new Slider(nextY(), Colors.hue(color), at -> setter.accept(Colors.withHue(color, (float) at, true)),
				at -> label + " hue: " + Math.round(at * 360)));
	}

	/** No blur or dark overlay: the orb has to stay visible. */
	@Override
	public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
		graphics.fill(0, 0, LEFT * 2 + WIDTH, height, 0x90000000);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	/** The projector can be broken while its menu is open. */
	@Override
	public void tick() {
		super.tick();
		if (projector.isRemoved()) onClose();
	}

	/** However the menu closes, the server gets the new settings, saves them and shows them to everyone. */
	@Override
	public void removed() {
		super.removed();
		// Not when the menu closes because you left the world.
		boolean connected = minecraft.getConnection() != null && ClientPlayNetworking.canSend(SaveSettingsPayload.TYPE);
		if (connected && !projector.isRemoved()) ClientPlayNetworking.send(new SaveSettingsPayload(projector.getBlockPos(), settings.save()));
	}

	private interface Change {
		void to(double at);
	}

	private interface Text {
		String of(double at);
	}

	private static final class Slider extends AbstractSliderButton {
		private final Change change;
		private final Text text;

		Slider(int y, double at, Change change, Text text) {
			super(LEFT, y, WIDTH, 20, Component.literal(text.of(at)), at);
			this.change = change;
			this.text = text;
		}

		@Override
		protected void updateMessage() {
			setMessage(Component.literal(text.of(value)));
		}

		@Override
		protected void applyValue() {
			change.to(value);
		}
	}
}
