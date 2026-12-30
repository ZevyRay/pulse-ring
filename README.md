# Pulse Ring

![The projector with a 3D ball, a 2D ring and other colours](docs/preview.png)

*Rendered preview, not an in-game screenshot.*

A Minecraft mod that adds a projector block with a floating ring or 3D ball of dots above it, inspired by the NCS music
visualizer. It reacts live to whatever your PC is playing: Spotify, YouTube, a game, anything.

## Features

- 3D ball or flat 2D ring
- Live settings menu for size, colours, glow, movement, position and more
- Separate settings for every projector, saved in your world
- Copy and paste settings between projectors

## Requirements

- Minecraft 26.3 (Java Edition)
- [Fabric Loader](https://fabricmc.net/use/) 0.19.5 or newer
- [Fabric API](https://modrinth.com/mod/fabric-api)

| System | Orb and menu | Reacts to sound |
| --- | --- | --- |
| Linux (PipeWire or PulseAudio) | Yes | Yes |
| Windows | Yes | Experimental, please report how it works for you |
| macOS | Yes | Not yet |

On Linux, the mod listens through `parec` or `pw-record`. Many distributions already include one of them. On Windows there
is nothing to install.

## Installation

1. Install Fabric Loader for Minecraft 26.3.
2. Download Pulse Ring from the **Releases** page of this repository.
3. Put it in your `mods` folder, together with Fabric API.

In multiplayer, the server needs the mod too.

## How to use

1. Craft the **Pulse Projector**: 8 diamonds around a jukebox.
2. Place it and play some music.
3. Right-click the block to change its settings.

If the orb does not react, the **Look** page of the menu shows the state of the sound capture.

### Commands

These need cheats or operator rights, and work with orbs that have no visible block.

| Command | What it does |
| --- | --- |
| `/pulsering spawn [x y z]` | Spawns a floating orb |
| `/pulsering edit` | Opens the menu of the nearest orb or projector |
| `/pulsering remove` | Removes the nearest orb made with a command |

## Good to know

- **Privacy:** audio is only analysed in memory. Nothing is recorded, saved or sent.
- **Sound:** the orb hears everything on your default output, including Minecraft itself.
- **Multiplayer:** everyone sees the same orb, but it moves to the sound of their own PC.
- **Performance:** only the 8 nearest orbs are drawn. If you lose FPS, lower "Dots per side" in the menu.
- **Transparency:** with opacity below 1, water and clouds can show over the dots. Turning on Improved Transparency in
  Video Settings can help.
- **Removing the mod:** only the projectors and orbs disappear from your world.

## Building from source

With a Java 25 JDK installed, run `./gradlew build` (`gradlew.bat build` on Windows). The mod ends up in `build/libs`.

## Credits and licence

The NCS-style dot movement is ported from [spicetify-visualizer](https://github.com/Konsl/spicetify-visualizer) by Konsl.
Most of the other code was written by Claude, an AI model by Anthropic. See [CREDITS.md](CREDITS.md) for everyone.

Released under the [MIT licence](LICENSE). This is an unofficial fan project, not affiliated with NoCopyrightSounds,
Mojang or Microsoft.
