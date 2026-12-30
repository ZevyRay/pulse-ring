package dev.ruben.pulsering;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Settings copied from one projector to paste on another. Kept in config/pulsering.properties, the file that held your
 * settings before version 2.0, so your old look can be pasted right away.
 */
final class Clipboard {
	private final Path file;

	Clipboard(Path file) {
		this.file = file;
	}

	void copy(Settings from) {
		try {
			Files.writeString(file, from.save());
		} catch (IOException e) {
			System.err.println("[Pulse Ring] Could not write " + file + ": " + e.getMessage());
		}
	}

	void paste(Settings to) {
		if (!Files.exists(file)) return;

		try {
			to.load(Files.readString(file));
		} catch (IOException e) {
			System.err.println("[Pulse Ring] Could not read " + file + ": " + e.getMessage());
		}
	}
}
