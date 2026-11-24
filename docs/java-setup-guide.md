# Java Setup Guide: JDK 21 LTS, `JAVA_HOME`, and Maven Wrapper

This guide explains how to install and configure a Java 21+ JDK and verify your toolchain across Windows, Linux, and macOS so every project in this repository builds cleanly.

---

## 1. Prerequisites Overview

Every project targets **Java 21 LTS** (`maven.compiler.release=21`) and compiles with `-Xlint:all`. You need:

- **JDK 21 LTS (or newer JDK that supports `--release 21`)** — A full **JDK** (`javac` + `java`) is required, not a JRE-only runtime (`03-Advanced/07-Java-Compiler-UI` and `18-Coding-Test-Platform` also require `javac` / `ToolProvider.getSystemJavaCompiler()`).
- **Maven Wrapper (`./mvnw` / `mvnw.cmd`)** — Included inside every project folder; downloads Apache Maven 3.9+ automatically on first run (no global `mvn` required).
- **Git 2.30+**

---

## 2. Windows Setup

### Option A: Eclipse Temurin JDK 21 via `winget` (Recommended)
1. Install Eclipse Temurin JDK 21 LTS:
   ```powershell
   winget install --id EclipseAdoptium.Temurin.21.JDK -e
   ```
2. Set `JAVA_HOME` (System or User Environment Variables) to the installed JDK directory, for example:
   ```powershell
   $env:JAVA_HOME = "C:\Program Files\Eclipse Adoptium\jdk-21.0.x-hotspot"
   $env:PATH = "$env:JAVA_HOME\bin;$env:PATH"
   ```
3. Verify both runtime and compiler:
   ```powershell
   java -version
   javac -version
   ```

### Option B: Portable Archive
Download the Windows x64 `.zip` build from [adoptium.net](https://adoptium.net/), extract it to `%USERPROFILE%\.jdks\jdk-21`, and point `JAVA_HOME` there.

---

## 3. Linux Setup (Ubuntu / Debian)

1. Install OpenJDK 21 JDK:
   ```bash
   sudo apt update
   sudo apt install -y openjdk-21-jdk git
   ```
2. Set `JAVA_HOME` (adjust architecture path if ARM64):
   ```bash
   export JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64
   export PATH="$JAVA_HOME/bin:$PATH"
   ```
3. Verify:
   ```bash
   java -version
   javac -version
   ```

---

## 4. macOS Setup

1. Install Eclipse Temurin 21 via Homebrew:
   ```bash
   brew install --cask temurin@21
   ```
2. Configure `JAVA_HOME`:
   ```bash
   export JAVA_HOME=$(/usr/libexec/java_home -v 21)
   ```
3. Verify `java -version` and `javac -version`.

---

## 5. Verifying Your Toolchain

Run a single project build using its included Maven Wrapper:

```bash
cd 01-Beginner/01-Grade-Calculator
./mvnw -B -ntp clean verify
```
(On Windows PowerShell: `.\mvnw.cmd -B -ntp clean verify`).

If `java -version` prints Java 17 or earlier, `maven-compiler-plugin` will fail on `--release 21`. Ensure `JAVA_HOME` points to JDK 21+ before invoking `mvnw`.
