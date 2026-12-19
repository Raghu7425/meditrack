# Setup Instructions

How to install the prerequisites and build, run, test and document MediTrack on Windows, macOS and Linux.

## 1. Prerequisites

| Tool | Version | Needed for |
|---|---|---|
| JDK (not just a JRE) | 17 or newer (tested with 21.0.7) | compiling and running |
| Git | any recent | cloning / publishing (optional) |
| Maven | 3.8+ | only if you prefer `mvn` over the scripts (optional) |

No other libraries are needed: MediTrack uses only the Java standard library.

### Install a JDK

- **Windows**: install Eclipse Temurin 21 (<https://adoptium.net>) or Oracle JDK 21 with the `.msi` installer.
- **macOS**: `brew install --cask temurin@21`
- **Ubuntu / Debian**: `sudo apt install openjdk-21-jdk`

### Verify

```powershell
java -version
```

```powershell
javac -version
```

Both must print version 17 or higher.

### Set `JAVA_HOME` (needed by Maven and some IDEs)

`JAVA_HOME` must point to the JDK folder that **contains `bin\javac.exe`**, for example
`C:\Program Files\Java\jdk-21`. A common mistake is a `JAVA_HOME` left pointing at an old or partly
uninstalled JDK. Maven then fails with *"The JAVA_HOME environment variable is not defined correctly"*.
Check it with:

```powershell
Test-Path "$env:JAVA_HOME\bin\javac.exe"
```

If that prints `False`, set it for your user account (then open a new terminal):

```powershell
[Environment]::SetEnvironmentVariable('JAVA_HOME', 'C:\Program Files\Java\jdk-21', 'User')
```

On macOS/Linux add `export JAVA_HOME=$(/usr/libexec/java_home -v 21)` (macOS) or
`export JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64` (Linux) to your shell profile.

The plain `javac` scripts below do **not** need `JAVA_HOME`.

## 2. Get the code

```bash
git clone <your-repository-url> meditrack
cd meditrack
```

(or unzip the project and open a terminal in the `meditrack` folder).

## 3. Build

| Option | Command | Output |
|---|---|---|
| PowerShell script | `.\scripts\build.ps1` | `out\` |
| bash script (macOS/Linux/Git Bash) | `./scripts/build.sh` | `out/` |
| Raw javac (bash) | `javac --release 17 -encoding UTF-8 -d out $(find src/main/java -name "*.java")` | `out/` |
| Maven | `mvn package` | `target/meditrack-1.0.0.jar` |

The scripts compile with `-Xlint:all`, and the code builds with **zero warnings**.

If PowerShell refuses to run scripts ("running scripts is disabled on this system"), allow local scripts for your user once:

```powershell
Set-ExecutionPolicy -Scope CurrentUser RemoteSigned
```

## 4. Run

```powershell
.\scripts\run.ps1 --seed
```

or `./scripts/run.sh --seed`, or `java -cp out com.airtribe.meditrack.Main --seed`, or with Maven
`java -jar target/meditrack-1.0.0.jar --seed`.

| Option | Meaning |
|---|---|
| `--seed` | add 6 sample doctors, 4 patients and 3 appointments (dated from tomorrow) when the clinic is empty |
| `--loadData` | load the CSV files saved by a previous run |
| `--dataDir <dir>` | use another data folder (default `data`; also `-Dmeditrack.dataDir=<dir>`) |
| `--help` | print usage |

Data is written to `<dataDir>/patients.csv`, `doctors.csv`, `appointments.csv` and `bills.csv` when you
exit with **0** (or when input ends). The binary backup (menu 7 > 3) is `<dataDir>/meditrack-backup.ser`.

## 5. Test

```powershell
.\scripts\test.ps1
```

or `./scripts/test.sh`. This builds, runs `TestRunner` (99 tests) and then a CLI end-to-end check with two
real JVM processes. The exit code is `0` only when everything passes. To run only the manual tests:

```powershell
java -cp out com.airtribe.meditrack.test.TestRunner
```

## 6. Generate JavaDoc (bonus deliverable)

```powershell
.\scripts\javadoc.ps1
```

or `./scripts/javadoc.sh`, then open `docs/javadoc/index.html`. Oracle's Windows installer only puts
`java`/`javac` on the `PATH`, so the PowerShell script also looks for `javadoc.exe` in `%JAVA_HOME%\bin`
and in `C:\Program Files\Java\*\bin`.

## 7. Open in an IDE

- **IntelliJ IDEA**: *File > Open* and select `pom.xml` (or the folder). Run configuration: main class
  `com.airtribe.meditrack.Main`, program arguments `--seed`. Run `TestRunner` the same way.
- **Eclipse**: *File > Import > Maven > Existing Maven Projects*.
- **VS Code**: install the "Extension Pack for Java", open the folder, and use *Run* above `main`.

## 8. Troubleshooting

| Symptom | Fix |
|---|---|
| `javac: command not found` / not recognized | Install a JDK (a JRE has no `javac`) and reopen the terminal. |
| Maven: "JAVA_HOME environment variable is not defined correctly" | Point `JAVA_HOME` at a folder containing `bin\javac.exe` (section 1). |
| `UnsupportedClassVersionError` | You are running with an older Java than 17; check `java -version`. |
| `javadoc` not recognized | Use `scripts/javadoc.ps1`, which locates it, or add `%JAVA_HOME%\bin` to `PATH`. |
| First command ignored when piping input in PowerShell | Handled: the app strips the byte-order mark PowerShell adds to piped input. |
| "Sample data skipped: the clinic already has data." | `--seed` only fills an empty clinic; use a new `--dataDir` or delete the `data` folder. |

## Publishing to GitHub

The project already has a local git history organised as one branch per layer, each merged into `main` with
`--no-ff` so the branch structure stays visible. Every commit compiles on its own.

| Branch | Contents |
|---|---|
| `main` | project skeleton (build file, `.gitignore`, `.gitattributes`) and the merges below |
| `feature/domain-model` | constants, exceptions, validation/date/ID utilities, entities, interfaces, `DataStore<T>` |
| `feature/services` | `AIHelper`, patient/doctor/appointment services, billing, analytics, persistence |
| `feature/console-ui` | `Main` console and build/run scripts |
| `test/test-runner` | `TestRunner` and the CLI end-to-end scripts |
| `docs/documentation` | README, docs, JavaDoc |

See it with `git log --oneline --graph --all`. To publish it, create an **empty** repository on GitHub
(no README or licence, so the histories don't conflict), then push `main` and all branches:

```bash
git remote add origin https://github.com/<your-user>/meditrack.git
git push -u origin --all
```

`out/`, `target/` and `data/` are excluded by `.gitignore`. `.gitattributes` keeps the `.sh` scripts in LF
line endings so they still run on macOS/Linux after a Windows checkout.

## Walkthrough video script

A 2-3 minute walkthrough could cover:

1. (20 s) The problem and the package structure (`tree` or the IDE project view).
2. (40 s) `run --seed`: list doctors, use the AI assistant to book a dermatologist, show the SMS notification.
3. (30 s) Try to double-book: show the error with the suggested next free slot.
4. (30 s) Complete an appointment for the senior patient and show the discounted invoice; pay a bill.
5. (20 s) Reports menu; exit, then restart with `--loadData` to show persistence.
6. (20 s) Run `scripts/test.ps1` and show `ALL TESTS PASSED` and the CLI end-to-end checks.
