# 19-Music-Player-App

A Java 21 Swing desktop music player with built-in WAV/AIFF/AU streaming and pinned MP3 SPI decoding (`mp3spi` + `JLayer`), streaming `SourceDataLine` playback with stream-reopen seeking, volume/mute `FloatControl`, no-repeat shuffle bag, repeat modes (`OFF`/`ALL`/`ONE`), drag-and-drop row reordering, UTF-8 `.m3u8` relative-path playlists, JSON session restore, and keyboard shortcuts (`Space`, `Left`/`Right` ±5 s).

---

## 1. Overview
**19-Music-Player-App** separates playlist curation (`PlaylistModel`), deterministic queue rules (`PlaybackQueue`), UTF-8 `.m3u8` serialization (`M3uCodec`), JSON session persistence (`SessionStore`), playback state orchestration (`PlayerController`), and `AudioEngine` streaming (`SoundAudioEngine` / `NullAudioEngine`) from the thin Swing UI (`MusicFrame`).

---

## 2. Problem Statement
Desktop media players often fail silently on missing files, repeat already-played songs mid-shuffle, tie playlist logic tightly to Swing tables, commit binary test audio files into Git, or block audio hardware in unit tests.

---

## 3. Objectives
- Open audio files/folders (`.wav`, `.aiff`, `.au`, `.mp3`), display playlist metadata, drag-reorder rows, and remove items without breaking active playback state.
- Implement pure next/prev rules across `Shuffle` (no repeats until every song plays once) and `RepeatMode` (`OFF`, `ALL`, `ONE`).
- Stream audio via `javax.sound.sampled.SourceDataLine` (`SoundAudioEngine`) supporting PCM transcoding for MP3, frame-skip seeking, and `FloatControl` gain/mute.
- Persist `.m3u8` playlists using UTF-8 and relative paths (`M3uCodec`), save/restore playback sessions in JSON (`SessionStore`), skip/mark corrupt files safely, and generate synthetic WAV test fixtures strictly in code (`WavFactory`).

---

## 4. Features
- **Exhaustive Queue State Machine (`PlaybackQueue`)**: Maintains no-repeat shuffle bag, previous-track stack, and index adjustments across additions, deletions, and drag reordering.
- **Pluggable `AudioEngine`**: `SoundAudioEngine` streams decoded 16-bit PCM frames to `SourceDataLine`; `NullAudioEngine` exercises real `AudioSystem.getAudioFileFormat` inspection for deterministic tests without speakers.
- **UTF-8 `.m3u8` & JSON Session Restore**: Preserves Unicode track titles (`Café — Élan`) with portable paths relative to playlist location.
- **Keyboard Shortcuts & Drag Reorder (`MusicFrame`)**: `Space` plays/pauses, `Left`/`Right` seeks ±5 s, and `TransferHandler` enables drag-and-drop row reordering.

---

## 5. Technology Stack
- **Java Version**: Java 21 LTS (`maven.compiler.release=21`) — immutable records (`Track`, `AudioInfo`, `SessionSnapshot`), switch expressions, text blocks.
- **Audio & MP3 SPI**: `javax.sound.sampled` + `com.googlecode.soundlibs:mp3spi:1.9.5.4` & `jlayer:1.0.1.4` (pinned with legacy JUnit 4 excluded cleanly for Java Sound MP3 playback support).
- **JSON Persistence**: `com.fasterxml.jackson.core:jackson-databind:2.23.0`.
- **Packaging & Quality**: `maven-shade-plugin` (`3.6.2` with `ServicesResourceTransformer` preserving `META-INF/services` SPI registrations), JUnit 5 (`5.14.4`), JaCoCo (`0.8.16`), Google Checkstyle (`14.4.0`), SpotBugs (`4.10.5`).
- **Internet / External Service Required**: No.

---

## 6. Folder Structure
```text
19-Music-Player-App/
├── config/checkstyle.xml
├── .mvn/wrapper/maven-wrapper.properties
├── mvnw
├── mvnw.cmd
├── pom.xml
├── .gitignore
├── README.md
└── src/
    ├── main/java/dev/javaprojects/musicplayer/
    │   ├── AudioEngine.java
    │   ├── M3uCodec.java
    │   ├── Main.java
    │   ├── MusicException.java
    │   ├── MusicFrame.java
    │   ├── PlaybackQueue.java
    │   ├── PlayerController.java
    │   ├── PlaylistModel.java
    │   ├── SessionStore.java
    │   ├── Track.java
    │   └── WavFactory.java
    └── test/java/dev/javaprojects/musicplayer/
        └── MusicPlayerTest.java
```

---

## 7. Prerequisites
- **JDK 21+** (`java` and `javac`)
- System sound mixer + display for live interactive playback

---

## 8. Build and Run

### Windows (PowerShell / CMD)
```powershell
.\mvnw.cmd -B -ntp clean verify
.\mvnw.cmd -B -ntp clean verify -Pquality
java -jar target\music-player-app-1.0.0.jar
java -jar target\music-player-app-1.0.0.jar --demo
```

### Linux / macOS
```bash
./mvnw -B -ntp clean verify
./mvnw -B -ntp clean verify -Pquality
java -jar target/music-player-app-1.0.0.jar
java -jar target/music-player-app-1.0.0.jar --demo
```

---

## 9. Testing Instructions
```bash
./mvnw -B -ntp clean verify -Pquality
```
JaCoCo line coverage is `429/615` (`69.8%`) across core non-UI/non-hardware classes (`PlaybackQueue` `79.6%`, `M3uCodec` `79.7%`, `Track` `75.0%`, `SessionStore` `70.0%`, `WavFactory` `88.9%`) and `565/972` (`58.1%`) across all non-`Main` classes including the unmocked `SoundAudioEngine` mixer thread (`0/137`). Tests verify all Shuffle × Repeat mode combinations, UTF-8 relative `.m3u8` round trips, removing the active track, synthetic 1-second WAV duration inspection, corrupt/missing file skip-and-mark behavior, JSON session restore, and EDT UI mounting/disposal.

---

## 10. Demo Evidence
Captured from real invocations of `target\music-player-app-1.0.0.jar`:

```text
> java -jar target\music-player-app-1.0.0.jar --demo
DemoTracks=3 Track1DurationMs=1000 ActiveTrack=second MissingStatus=MISSING_OR_CORRUPT Shuffle=true

> java -jar target\music-player-app-1.0.0.jar --badflag
Error: Unknown option: --badflag
(Exit code: 2)
```

---

## 11. Known Limitations & Honest Status Notes
- Actual audible audio output through physical speakers (`SoundAudioEngine` / `SourceDataLine`) and live `.mp3` hardware playback are **UNVERIFIED** without interactive hardware listening and local MP3 files; duration probing, WAV synthesis, queue transitions, and seek math are tested directly in `MusicPlayerTest`.
- Session state is saved by default to `~/.music-player-app/session.json` unless `--session <file>` is given.

---

## 12. Testing Status
- **Built**: Yes (`maven.compiler.release=21` compiled with `-Xlint:all -Werror`, zero warnings; Checkstyle + SpotBugs `-Pquality` passed with 0 findings).
- **Run**: Yes (`--demo` verifying synthetic 1 s WAV, UTF-8 M3U8, missing file marking, and shuffle queue; `--badflag` returning exit code `2`).
- **Tested**: 5 / 5 JUnit 5 tests passed (0 failed, 0 skipped), including EDT UI smoke test.
- **Unverified**: Actual audible speaker playback via hardware `SourceDataLine` and physical `.mp3` stream decoding.
