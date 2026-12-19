# JVM Report

This report explains how the Java Virtual Machine runs MediTrack: compiling to bytecode, class loading,
memory areas, the execution engine, garbage collection and the memory model. Numbers and listings come
from real runs of this project on **Oracle JDK 21.0.7 (HotSpot, 64-bit) on Windows 11**, compiled with
`javac --release 17`.

## 1. JDK, JRE and JVM

| Component | What it is | Used by MediTrack for |
|---|---|---|
| **JVM** | The virtual machine that loads `.class` files, verifies them and executes bytecode (interpreter + JIT), manages memory and threads. | running `Main` and `TestRunner` |
| **JRE** | JVM + the standard class library (`java.base`, `java.time`, ...). Since JDK 11 it is no longer shipped separately. | `java.util`, `java.time`, `java.io`, `java.util.concurrent` |
| **JDK** | JRE + development tools: `javac`, `javadoc`, `javap`, `jar`, `jshell`, `jcmd`... | compiling, JavaDoc, inspecting bytecode |

## 2. From source code to a running program ("write once, run anywhere")

```text
 *.java  --javac-->  *.class (bytecode, platform-independent)  --java-->  JVM on Windows / macOS / Linux
                                                                          |- class loader subsystem
                                                                          |- runtime data areas
                                                                          '- execution engine (interpreter + JIT + GC)
```

`javac` produces **bytecode**, not machine code. The same `out/` folder runs unchanged on any OS that has a
JVM: the JVM, not the program, is platform specific. Because the project is compiled with `--release 17`, the
class files have **major version 61**, so they run on Java 17 and every later JVM:

```text
> javap -v -cp out com.airtribe.meditrack.Main | findstr version
  minor version: 0
  major version: 61
```

Bytecode is a stack-machine instruction set. `Appointment.isActive()` (one line of Java) compiles to:

```text
public boolean isActive();
  Code:
     0: aload_0                // push 'this' onto the operand stack
     1: getfield      #67      // Field status:Lcom/airtribe/meditrack/entity/AppointmentStatus;
     4: invokevirtual #88      // Method AppointmentStatus.isActive:()Z   (virtual = polymorphic dispatch)
     7: ireturn                // return the int/boolean on top of the stack
```

## 3. Class loader subsystem

### 3.1 The three built-in loaders and parent delegation

| Loader | Loads | MediTrack examples |
|---|---|---|
| Bootstrap (native) | core modules (`java.base`) | `java.lang.String`, `java.util.ArrayList`, `java.time.LocalDateTime` |
| Platform | other JDK modules, e.g. `java.sql` | none needed by MediTrack |
| Application (system) | the class path (`-cp out`) | `com.airtribe.meditrack.*` |

A loader first asks its **parent**. Only if the parent cannot find the class does it look itself. So nobody
can replace `java.lang.String` by putting a fake one on the class path.

### 3.2 Loading, linking, initialisation

1. **Loading**: read the `.class` bytes and create the class's runtime representation in **Metaspace**.
2. **Linking**:
   - *Verification*: the bytecode verifier checks type safety (no stack under/overflow, valid jumps, correct types).
   - *Preparation*: static fields get default values (`null`, `0`).
   - *Resolution*: symbolic references (like `#67` above) are resolved to real fields/methods, lazily.
3. **Initialisation**: the class's `<clinit>` runs: static field initialisers and `static {}` blocks, in source order, **exactly once, thread-safely**.

`Constants` shows the difference between compile-time constants and initialised statics. `APP_NAME` is a
compile-time constant: it is stored as a `ConstantValue` attribute and inlined into the classes that use it,
so no code runs for it. Values that need code (`LocalTime.of`, `new BigDecimal`, the `meditrack.dataDir`
system property) are assigned in `<clinit>`:

```text
static {};
  Code:
     0: bipush        9
     2: iconst_0
     3: invokestatic  #14   // Method java/time/LocalTime.of:(II)Ljava/time/LocalTime;
     6: putstatic     #20   // Field CLINIC_OPENING_TIME:Ljava/time/LocalTime;
   ...
    66: ldc           #55   // String meditrack.dataDir
    68: invokestatic  #57   // Method java/lang/System.getProperty:(Ljava/lang/String;)Ljava/lang/String;
   ...
    92: putstatic     #75   // Field DATA_DIR:Ljava/lang/String;
    95: return
```

**`IdGenerator` relies on these guarantees.** Its singleton lives in a nested `Holder` class. The JVM
initialises `Holder` only on the first call to `getInstance()`, and class initialisation is thread-safe, so
the singleton is lazy and safe without `synchronized` or `volatile` (the *initialization-on-demand holder* idiom).

### 3.3 Lazy loading, measured

Classes are loaded on first use, not at start-up. With `-Xlog:class+load`:

| Run | MediTrack classes loaded | All classes loaded |
|---|---|---|
| `Main --help` | 7 (`Main`, `Main$LaunchOptions`, `Constants`, the two exception classes and `AppointmentObserver` referenced by `Main`, `Main$EndOfInputException`) | — |
| `Main --seed` + report + exit | 79 class-load events (entities, services, utilities and generated lambda classes) | 1,487 (JDK + app) |

```text
> java -Xlog:class+load=info -cp out com.airtribe.meditrack.Main --help
[...][info][class,load] com.airtribe.meditrack.Main source: file:/.../out/
[...][info][class,load] com.airtribe.meditrack.Main$LaunchOptions source: file:/.../out/
[...][info][class,load] com.airtribe.meditrack.constants.Constants source: file:/.../out/
```

`--help` never touches `Patient` or `AppointmentService`, so the JVM never loads them.

## 4. Runtime data areas

```text
 Shared by all threads                         Per thread
+---------------------------------------+     +----------------------------+
| Heap: all objects and arrays           |     | JVM stack: one frame per   |
|   Patient, Doctor, Appointment, Bill,  |     |   method call (locals,     |
|   ArrayList, ConcurrentHashMap, String |     |   operand stack)           |
+---------------------------------------+     | PC register                |
| Metaspace: class metadata, methods,    |     | Native method stack        |
|   constant pools (native memory)       |     +----------------------------+
+---------------------------------------+
| Code cache: JIT-compiled machine code  |
+---------------------------------------+
```

How MediTrack uses each area when booking an appointment from the menu:

| Area | What lives there during `appointmentService.bookAppointment("P001", "D002", 2026-12-20T10:00, "Fever")` |
|---|---|
| **Stack** (main thread) | frames for `Main.run` > `Main.execute` > `Main.bookAppointment` > `AppointmentService.bookAppointment` > `findActiveClash` > stream lambdas. Each frame holds its local variables, e.g. the references `patient`, `doctor`, `dateTime` (references, not the objects). |
| **Heap** | the `Patient`/`Doctor` objects found in the `DataStore`'s `ConcurrentHashMap`, the new `Appointment`, the `LocalDateTime`, temporary `String`s built for messages, stream pipeline objects. |
| **Metaspace** | the class data of `AppointmentService`, `Appointment`, `Validator`, the lambda classes, and the bytecode of every method. |
| **Code cache** | machine code for hot methods once the JIT compiles them (for example `String.format` internals, `DateUtil.nextSlot` when the slot finder loops). |

Stack frames disappear when a method returns. Heap objects stay alive as long as something references them:
a booked `Appointment` is referenced by the store's map, so it lives until the program ends or it is removed.

## 5. Execution engine

- **Interpreter**: starts executing bytecode immediately, one instruction at a time.
- **JIT compiler** (HotSpot, *tiered compilation*, `TieredCompilation=true`): methods that run often are compiled to
  native code, first quickly by **C1** (with profiling), then, if still hot, by **C2** with aggressive
  optimisations (inlining, escape analysis, loop unrolling). In MediTrack this matters for the slot search
  (`AIHelper.suggestNextSlot` can test hundreds of slots) and the 2,000-ID concurrency test.
- **Code cache**: `ReservedCodeCacheSize = 240 MB`, `SegmentedCodeCache` enabled on this machine.

Short console sessions run mostly in the interpreter. Long-running workloads such as the test suite benefit
from the JIT, which is why the second run of a hot path is much faster than the first.

## 6. Garbage collection

This JVM's defaults (from `java -XX:+PrintCommandLineFlags -version` and `-XX:+PrintFlagsFinal`):

| Setting | Value on the test machine | Meaning |
|---|---|---|
| Collector | `-XX:+UseG1GC` | G1, the default server collector since Java 9 |
| Initial heap | about 126 MB | 1/64 of physical memory |
| Maximum heap | about 1.95 GB | 1/4 of physical memory |
| Compressed oops | `-XX:+UseCompressedOops` | 32-bit object references on a 64-bit JVM (smaller heap use) |

G1 splits the heap into regions and collects the **young generation** (new, mostly short-lived objects) often
and cheaply. MediTrack creates many short-lived objects: formatted strings, `Optional`s and stream pipelines.
They die young and are reclaimed quickly. Long-lived objects (patients, doctors, appointments held by the
`DataStore`) survive and are promoted to the old generation.

The **whole 99-test suite** triggered a single young collection:

```text
> java -Xlog:gc -cp out com.airtribe.meditrack.test.TestRunner
[0.007s][info][gc] Using G1
[0.373s][info][gc] GC(0) Pause Young (Normal) (G1 Evacuation Pause) 23M->2M(126M) 4.245ms
```

23 MB of mostly garbage shrank to 2 MB live data in a 4 ms pause. GC frees **memory** only. Files and streams
are released deterministically with **try-with-resources** in `CSVUtil` and `SerializationUtil`, never left
to the collector.

Useful tuning flags (not needed for this app): `-Xms`/`-Xmx` (heap size), `-XX:+UseZGC` (low-pause collector),
`-Xlog:gc*` (detailed GC logging).

## 7. Java Memory Model and concurrency in MediTrack

The JVM may reorder instructions and cache values per CPU core. The Java Memory Model defines
**happens-before** rules that make one thread's writes visible to another. MediTrack uses them as follows:

| Construct | JVM mechanism | Used in |
|---|---|---|
| `synchronized` methods | monitor enter/exit (`monitorenter` / `monitorexit`, ACC_SYNCHRONIZED). Mutual exclusion plus a happens-before edge between unlock and the next lock | `AppointmentService.bookAppointment/reschedule/cancel/complete`, `Bill.pay` |
| `AtomicInteger` | lock-free compare-and-swap (CAS) CPU instructions | `IdGenerator` counters |
| `ConcurrentHashMap` | fine-grained locking + CAS; safe concurrent reads | `DataStore<T>` |
| `CopyOnWriteArrayList` | immutable snapshot per write; iteration never fails | observer list, notification log |
| `volatile` | visibility without locking | `NotificationService.consoleOutputEnabled` |
| Immutable objects | `final` fields are safely published after construction | `BillSummary`, `LocalDateTime`, `BigDecimal` |

The concurrency test sends 16 threads at the same doctor slot simultaneously (released together by a
`CountDownLatch`). Thanks to the monitor on `bookAppointment`, exactly one succeeds. Removing `synchronized`
made the test fail with 4 successful bookings in one run.

## 8. Other JVM features used

- **Serialization**: `ObjectOutputStream` writes the object graph with class descriptors. Shared references
  are written once, so after `restore` two appointments of the same patient still point to **one** `Patient`
  object (verified in `TestRunner`). `serialVersionUID` is declared on every serializable class to keep
  saved backups compatible across recompiles.
- **Deserialization filter** (`ObjectInputFilter`, JEP 290): only MediTrack classes and a few JDK packages may
  be instantiated from a backup file. The JVM rejects anything else before creating it
  (`InvalidClassException`), which blocks deserialization gadget attacks.
- **Records, enums, switch expressions**: compiled to ordinary classes. For example, `enum` constants are
  `public static final` fields created in `<clinit>`.
- **Exceptions**: each method has an exception table. On `throw`, the JVM searches it for a matching handler,
  unwinding stack frames until one is found, which is how `Main.execute` catches errors from deep in a service.

## 9. Commands used for this report

```text
java -version
javap -c -p -cp out com.airtribe.meditrack.entity.Appointment
javap -v -cp out com.airtribe.meditrack.constants.Constants
java -Xlog:class+load=info -cp out com.airtribe.meditrack.Main --help
java -XX:+PrintCommandLineFlags -version
java -XX:+PrintFlagsFinal -version
java -Xlog:gc -cp out com.airtribe.meditrack.test.TestRunner
```

(`javap` is in `<JDK>\bin`; on Windows it may not be on the `PATH` by default.)
