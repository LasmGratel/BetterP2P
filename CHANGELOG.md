# Changelog

All notable changes to this project will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

**Fabric**: Requires [Architectury API (fabric)](https://modrinth.com/mod/architectury-api/versions?g=1.20.1&l=fabric), [Fabric Language Kotlin](https://modrinth.com/mod/fabric-language-kotlin/versions?g=1.20.1)

**Forge**: Requires [Architectury API (forge)](https://modrinth.com/mod/architectury-api/versions?g=1.20.1&l=forge), [Kotlin for Forge](https://modrinth.com/mod/kotlin-for-forge/versions?l=forge&g=1.20.1)

**Please choose the corrent corresponding dependencies for your mod loader!**

## [Unreleased]

### Added

- Many-to-many P2P management: a frequency is now managed as a network with any number of inputs and outputs
- Reworked GUI: P2Ps are listed by network (collapsible), with the inputs and outputs of each network and its problems (no input, no output, offline P2Ps)
- Select any number of P2Ps (click, Shift+Click for a range, the box of a network, or Ctrl+A), then:
  - "+ In" / "+ Out" on a network adds them to it as inputs or outputs
  - "New network", "Merge", "Unbind" and "Type" act on the whole selection
- Click the arrow of a P2P to switch it between input and output, click the name of a network to rename it
- Distance to each P2P, selected P2Ps are highlighted in the world
- Forge: [Modern AE2 Additions](https://github.com/Omicron-Industries/MAE2) 2.x Multi P2P tunnels (item, fluid, FE, redstone, pattern, EU) are listed and managed like the other P2Ps. Each kind of Multi P2P tunnel has its own frequencies, so a network never mixes kinds; changing the type of a network between normal and Multi P2P tunnels gives it a new frequency. Their icons are marked with an "M"
- GameTests for the P2P network logic (`./gradlew :fabric:runGametest`), and for the Multi P2P tunnels (`./gradlew :forge:runGametest`, with MAE2)

### Changed

- Binding no longer disconnects anything: adding an input keeps the existing one
- The card no longer has modes (Bind as Output / Bind as Input / Copy / Unbind): each action is a button
- Renaming a P2P renames every P2P of its network, and P2Ps joining a network take its name
- Changing the type of a P2P converts its whole network, including every input
- Network channel renamed to `networking_channel_v2`, client and server must both be updated

### Fixed

- AE2 forgets the input of a frequency when one of several inputs is removed; opening or refreshing the GUI registers a remaining input again
- Frequencies are shown as 4 hex digits like AE2 does, instead of a doubled value
- Position and dimension tooltips were not formatted
- Network packets were handled off the server thread

## [1.5.0] - 2024-12-23

### Added

- MAE2 Support
- Applied Mekanistics Support

### Changed

- Minimum AE2 version requires 15.3.0-beta
- Default Mode is set to "Bind Input"
- While in "Bind Input" mode, unbound P2P tunnels are sorted on the top of the list

### Fixed

- Massive P2P tunnels cause lag. Now only render outlines of <= 200 tunnels and in 50m range of player

## [1.4.3] - 2024-09-19

### Fixed

- Rare issue that crashes client when drawing outline (#19)

## [1.4.2] - 2024-07-23

### Added

- Crowdin integration
- Chinese (Simplified) localization
- Search bar tooltip

### Fixed

- Recipe for Advanced Memory Card

### Removed

- Cleanup unused code


## [1.4.1] - 2024-05-21

### Fixed

- Fixed a issue on Forge side that took over vanilla Block Outline render (#11).

## [1.4.0] - 2024-05-15

### Added

- 1.20.1 Support.

[1.4.2]: https://github.com/LasmGratel/BetterP2P/releases/tag/v1.4.2
[1.4.1]: https://github.com/LasmGratel/BetterP2P/releases/tag/v1.4.1
[1.4.0]: https://github.com/LasmGratel/BetterP2P/releases/tag/v1.4.0
