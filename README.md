# MediTrack - Clinic & Appointment Management System

MediTrack is a menu-driven console application in **Core Java** (no external libraries) that manages a
clinic's **patients, doctors, appointments and billing**. It is built to demonstrate object-oriented design,
SOLID principles, collections and generics, exceptions, file I/O, serialization, cloning, immutability,
design patterns, streams and concurrency, with a manual test suite (`TestRunner`, no JUnit).

| | |
|---|---|
| Language / runtime | Java 17+ (compiled with `--release 17`, tested on JDK 21) |
| Dependencies | None |
| Build | plain `javac` scripts (PowerShell and bash) or optional Maven `pom.xml` |
| Tests | `TestRunner`: 99 tests, plus a CLI end-to-end script that runs real JVM processes |
| Docs | [Setup](docs/Setup_Instructions.md) · [Design decisions](docs/Design_Decisions.md) · [JVM report](docs/JVM_Report.md) · [UML](docs/UML_Class_Diagram.md) · JavaDoc: `docs/javadoc/index.html` |

## Features

- **Patients**: register, list, search (keyword / exact age / age range), update contact details, add medical history, delete (blocked while appointment records exist).
- **Doctors**: register with specialization, fee and experience; search, filter by specialization, sort by fee, update fee, delete.
- **Appointments**: book, reschedule, cancel, complete. Enforced rules: future slots only, clinic hours 09:00-18:00, 30-minute slots, up to 90 days ahead, no double booking of a doctor *or* a patient. When a slot is taken the error suggests the **next free slot**.
- **Notifications** (Observer): every booking, reschedule, cancellation and completion produces a (simulated) SMS.
- **Billing**: bills for completed appointments, using a **Factory** + **Strategy** for pricing (standard, senior citizen 20%, follow-up visit within 30 days 30%; the best single discount wins) plus 5% tax; pay once by CASH / CARD / UPI / INSURANCE; immutable `BillSummary`.
- **AI assistant** (`AIHelper`, rule-based): maps symptoms to specializations, flags urgent symptoms, steers children to pediatrics, recommends doctors with their next free slot and can book directly.
- **Reports**: Streams-based analytics (appointments by status and per doctor, revenue, outstanding amount, average fee per specialization, busiest doctor, senior-citizen split).
- **Persistence**: CSV save/load (`--loadData`), automatic save on exit, and binary **serialization** backup/restore guarded by a deserialization allow-list filter.
- **Robust console**: invalid input never crashes the app; every error is reported with a clear message.

## Quick start

Requires a JDK 17 or newer (`java -version`, `javac -version`). See [docs/Setup_Instructions.md](docs/Setup_Instructions.md) for installation.

**Windows (PowerShell)**

```powershell
.\scripts\build.ps1
```

```powershell
.\scripts\run.ps1 --seed
```

```powershell
.\scripts\test.ps1
```

**macOS / Linux / Git Bash**

```bash
./scripts/build.sh
./scripts/run.sh --seed
./scripts/test.sh
```

**Plain commands (any OS, from the project root)**

```bash
javac --release 17 -d out $(find src/main/java -name "*.java")     # PowerShell: see scripts/build.ps1
java -cp out com.airtribe.meditrack.Main --seed
java -cp out com.airtribe.meditrack.test.TestRunner
```

**Maven (optional)**: `mvn package`, then `java -jar target/meditrack-1.0.0.jar --seed`.

## Usage

```text
java -cp out com.airtribe.meditrack.Main [options]
  --loadData        load previously saved CSV data at start-up
  --seed            add sample doctors, patients and appointments if the clinic is empty
  --dataDir <dir>   folder for CSV files and backups (default: data)
  --help            show this help
```

The data folder can also be set with `-Dmeditrack.dataDir=<dir>`. Data is saved to CSV automatically when
you choose **0. Save & exit** (or when input ends). Typical sessions:

| Goal | Command |
|---|---|
| First run with demo data | `run --seed` |
| Continue where you left off | `run --loadData` |
| Separate clinic / experiment | `run --dataDir C:\temp\clinic2` |

### Menu map

```text
MAIN MENU
 1. Patient management       register, view, search, search by age, update contact, add history, delete
 2. Doctor management        register, view, search, filter by specialization, sort by fee, update fee, delete
 3. Appointment management   book, view all / by patient / by doctor / upcoming, reschedule, cancel, complete (+ bill)
 4. Billing                  generate bill, pay, bill summary, invoice, all bills, unpaid bills
 5. AI assistant             symptom checker -> specialization, doctors, next free slot, optional booking
 6. Reports & analytics      clinic report (Streams)
 7. Data management          save CSV, reload CSV, binary backup, restore backup
 0. Save & exit
```

Dates are entered as `yyyy-MM-dd HH:mm` (for example `2026-12-20 10:30`). IDs are case-insensitive (`p001` finds `P001`).

## Demo walkthrough (sample run output)

Real output captured from `run --seed` (repeated menus trimmed, typed input shown after each prompt).

**Doctors and the AI assistant booking a dermatologist**

```text
Sample data added: 6 doctors, 4 patients, 3 appointments.
...
Select an option: 2
ID    | Name                     | Age | Phone          | Specialization | Fee | Experience
----------------------------------------------------------------------------------------------------
D001  | Dr. Asha Rao             |  45 | 9876500001     | Cardiology       | INR    800.00 | 18 yrs exp
D002  | Dr. Vikram Mehta         |  38 | 9876500002     | General Medicine | INR    400.00 | 10 yrs exp
D003  | Dr. Neha Kapoor          |  35 | 9876500003     | Dermatology      | INR    600.00 |  8 yrs exp
D004  | Dr. Arjun Iyer           |  50 | 9876500004     | Orthopedics      | INR    700.00 | 22 yrs exp
D005  | Dr. Priya Nair           |  42 | 9876500005     | Pediatrics       | INR    500.00 | 15 yrs exp
D006  | Dr. Sameer Khan          |  47 | 9876500006     | Neurology        | INR    900.00 | 20 yrs exp
6 record(s)
...
Select an option: 5
Rule-based assistant - suggestions only, not a medical diagnosis.
Describe the symptoms: I have an itchy rash on both arms
Patient ID (optional, enables booking): P004
Suggested specialization(s): Dermatology
Advice: Symptoms best match Dermatology.
Recommended doctors:
  1. D003 Dr. Neha Kapoor (Dermatology, 8 yrs exp, fee INR 600.00) - next free slot: 2026-12-20 09:00
Book Dr. Neha Kapoor at 2026-12-20 09:00 for Ananya Gupta? (y/n): y
  [SMS to 9123400004] Dear Ananya Gupta, your appointment A004 with Dr. Neha Kapoor is confirmed for 2026-12-20 09:00.
Appointment booked successfully: A004 on 2026-12-20 09:00 with Dr. Neha Kapoor
```

**Completing an appointment and billing a senior citizen (20% discount, then 5% tax)**

```text
Select an option: 8
Appointment ID: A002
  [SMS to 9123400002] Dear Meera Joshi, thank you for visiting Dr. Asha Rao. Your bill for A002 will follow.
Appointment A002 marked as COMPLETED.
Generate the bill now? (y/n): y
--------------------------------------------------
 INVOICE B002                  Appointment A002
 Patient : Meera Joshi (P002)
 Doctor  : Dr. Asha Rao (D001)
 Date    : 2026-12-19 21:28
--------------------------------------------------
 Consultation fee                 INR     800.00
 Discount (Senior citizen 20%)    INR    -160.00
 Tax (5%)                         INR      32.00
--------------------------------------------------
 TOTAL                            INR     672.00
 Status  : UNPAID
--------------------------------------------------
```

**Paying a bill and viewing its immutable summary**

```text
Select an option: 2
Bill ID: B001
Amount due: INR 420.00
Payment method (CASH/CARD/UPI/INSURANCE): UPI
Payment of INR 420.00 received for bill B001 via UPI.
...
Select an option: 3
Bill ID: B001
Bill summary B001 (2026-12-19 21:28)
  Patient : Rahul Sharma
  Doctor  : Dr. Vikram Mehta
  - Consultation fee : INR 400.00
  - Discount         : INR 0.00 (Standard)
  - Tax (5%)         : INR 20.00
  Total   : INR 420.00 [PAID]
```

**Reports (Streams)**

```text
====================================================
 CLINIC REPORT
====================================================
 Patients            : 4 (senior citizens: 1, average age: 34.5)
 Doctors             : 6
 Appointments        : 4 (CONFIRMED=2, CANCELLED=0, COMPLETED=2)
 Bills               : 2 (paid: 1, unpaid: 1)
 Revenue collected   : INR 420.00
 Outstanding amount  : INR 672.00

 Appointments per doctor (excluding cancelled):
   D001 Dr. Asha Rao                  1
   D002 Dr. Vikram Mehta              1
   D003 Dr. Neha Kapoor               1
   D005 Dr. Priya Nair                1

 Average consultation fee by specialization:
   General Medicine     INR     400.00
   Cardiology           INR     800.00
   Dermatology          INR     600.00
   Neurology            INR     900.00
   Orthopedics          INR     700.00
   Pediatrics           INR     500.00

 Busiest doctor      : Dr. Asha Rao (1 appointment(s))
====================================================
```

**Business rules and input errors are reported, never crash the app**

```text
Patient ID: P002
Doctor ID: D002
Next available slot for Dr. Vikram Mehta: 2026-12-20 09:00
Date & time (yyyy-MM-dd HH:mm, blank = next available): 2026-12-20 10:00
Reason for visit (optional): Fever
Error: Dr. Vikram Mehta is already booked at 2026-12-20 10:00 (appointment A001). Next available slot: 2026-12-20 10:30.
...
Date & time (yyyy-MM-dd HH:mm, blank = next available): 2026-12-20 10:15
Error: Appointments must start on a 30-minute boundary (e.g. 10:00 or 10:30)
...
Full name: Riya Sen
Age: abc
Error: Age must be a whole number, got 'abc'
```

**Saving on exit and restarting with `--loadData`**

```text
Select an option: 0
Data saved to C:\...\meditrack\data
Thank you for using MediTrack. Goodbye!

> run --loadData
Loaded 4 patient(s), 6 doctor(s), 4 appointment(s), 2 bill(s) from data
```

The saved files are plain CSV, for example `data/bills.csv`:

```text
id,appointmentId,patientId,patientName,doctorId,doctorName,consultationFee,discount,tax,totalAmount,pricingPolicy,generatedAt,paid,paymentMethod,paidAt
B001,A001,P001,Rahul Sharma,D002,Dr. Vikram Mehta,400.00,0.00,20.00,420.00,Standard,2026-12-19 21:28,true,UPI,2026-12-19 21:28
B002,A002,P002,Meera Joshi,D001,Dr. Asha Rao,800.00,160.00,32.00,672.00,Senior citizen 20%,2026-12-19 21:28,false,,
```

## Testing

`scripts/test.ps1` (or `scripts/test.sh`) builds the project and runs two stages:

1. **`TestRunner`** (`java -cp out com.airtribe.meditrack.test.TestRunner`): 99 manual tests in 15 groups.
   They cover validation, dates, CSV, the ID generator, the generic `DataStore`, entities (polymorphism,
   deep vs shallow cloning, immutability, state machine), all services, concurrency (16 threads racing for
   one slot: exactly one wins), billing math, the AI helper, analytics, persistence (CSV round trip, bad rows,
   serialization identity, deserialization filter), and **end-to-end tests that drive the real menus** with
   scripted input. Exit code 0 means all passed.
2. **CLI end-to-end**: two separate `java` processes with piped keyboard input. The first registers a doctor
   and patient, books, completes, bills and pays, then exits. The second restarts with `--loadData` and
   verifies everything was restored from disk. It also checks `--help` and the exit code for unknown options.

Sample result:

```text
== Concurrency ==
  [PASS] only one of 16 simultaneous bookings for the same slot succeeds
  [PASS] concurrent bookings of different slots all succeed with unique IDs
  [PASS] a bill can be paid only once even under contention
...
== End-to-end: console UI driven by scripted input ==
  [PASS] full workflow: register, book, clash, complete + bill, pay, AI, report, save
  [PASS] restart with --loadData restores everything and continues IDs
  [PASS] invalid input never crashes the app; end of input saves and exits
  [PASS] sample data: AI booking, reschedule, cancel, backup and restore
  [PASS] command-line options are parsed

============================================================
RESULT: 99 passed, 0 failed, 99 total (691 ms)
ALL TESTS PASSED

### Stage 2/2: CLI end-to-end (real JVM processes, piped input, restart with --loadData)
  [PASS] Doctor registered successfully: D001 - Dr. Script Heart (Cardiology)
  [PASS] Appointment booked successfully: A001 on 2026-12-21 11:00 with Dr. Script Heart
  [PASS] Payment of INR 630.00 received for bill B001 via CASH.
  [PASS] Loaded 1 patient(s), 1 doctor(s), 1 appointment(s), 1 bill(s)
  ...
CLI END-TO-END: ALL CHECKS PASSED
```

To check that the tests really catch bugs, deliberately broken copies of the code were run against them.
Removing the booking lock, changing the tax rate, making `clone()` shallow, removing the double-booking check
and skipping the ID resync after loading each made at least one test fail.

## Project structure

```text
meditrack/
├── src/main/java/com/airtribe/meditrack/
│   ├── Main.java                      console UI + composition root (wires services together)
│   ├── constants/Constants.java       app-wide constants, static initialiser block
│   ├── entity/                        Person (abstract), Doctor, Patient, Appointment, Bill (+Builder),
│   │                                  BillSummary (immutable), enums: Specialization, AppointmentStatus, PaymentMethod
│   ├── service/                       PatientService, DoctorService, AppointmentService, BillingService,
│   │   │                              AnalyticsService, NotificationService (observer), PersistenceService
│   │   └── billing/                   BillFactory + Standard / SeniorCitizen / FollowUp strategies
│   ├── util/                          Validator, DateUtil, CSVUtil, IdGenerator (singleton), DataStore<T>,
│   │                                  SerializationUtil, AIHelper
│   ├── exception/                     AppointmentNotFoundException (checked), InvalidDataException (unchecked)
│   ├── interfaces/                    Searchable<T>, Payable, Identifiable, AppointmentObserver, BillingStrategy
│   └── test/TestRunner.java           manual tests, no JUnit
├── docs/                              JVM_Report.md, Setup_Instructions.md, Design_Decisions.md,
│                                      UML_Class_Diagram.md, javadoc/ (generated HTML)
├── scripts/                           build / run / test / javadoc (.ps1 and .sh)
└── pom.xml                            optional Maven build
```

> **Note on the `interface/` package.** The assignment lists a package named `interface`, but `interface` is a
> reserved Java keyword, so `package com.airtribe.meditrack.interface;` does not compile. The package is named
> **`interfaces`** instead (see [Design_Decisions.md](docs/Design_Decisions.md#1-package-structure)).

## Where each concept is demonstrated

| Concept | Where |
|---|---|
| Encapsulation, validation in setters | `Person`, `Doctor`, `Patient` (private fields, validating `final` setters) |
| Inheritance, constructor chaining (`this(...)`, `super(...)`) | `Doctor`/`Patient extends Person`; `Patient` constructors |
| Abstraction, template method | abstract `Person.getRole()` / `describeRoleDetails()`, `final toDisplayString()` |
| Polymorphism: overriding / overloading | `printPeople(List<? extends Person>)` in `Main`; `PatientService.search(String / int / int,int)` |
| Interfaces with default & static methods | `Searchable`, `Payable`, `BillingStrategy` |
| Enums with fields & behaviour | `Specialization`, `AppointmentStatus`, `PaymentMethod` |
| Generics, bounded types, wildcards | `DataStore<T extends Identifiable>`, `addAll(Collection<? extends T>)`, `findAll(Predicate<? super T>)` |
| Collections | `ConcurrentHashMap`, `EnumMap`, `TreeMap`, `ArrayList`, `CopyOnWriteArrayList`, `List.copyOf` |
| Comparable / Comparator | `Appointment implements Comparable`; `IdGenerator.ID_ORDER`; fee/experience/name comparators |
| Checked vs unchecked exceptions, chaining | `AppointmentNotFoundException` vs `InvalidDataException(msg, cause)` |
| try-with-resources, file I/O | `CSVUtil` (atomic write via temp file), `SerializationUtil` |
| Serialization (+ safe deserialization) | `PersistenceService.backup/restore`, `ObjectInputFilter` allow-list |
| Deep vs shallow cloning | `Patient.clone()` vs `Patient.shallowCopy()`, `Appointment.clone()` |
| Immutability | `BillSummary` (final class, final fields, defensive copy, `withPaid`) |
| Design patterns | Singleton (`IdGenerator`), Factory (`BillFactory`), Strategy (billing), Observer (`AppointmentObserver`), Builder (`Bill.Builder`), Template Method (`Person`) |
| Streams & lambdas | `AnalyticsService` (`groupingBy`, `partitioningBy`, `averagingDouble`, `reduce`), services, `AIHelper` |
| Concurrency | `AtomicInteger` IDs, `ConcurrentHashMap` store, `synchronized` booking/payment, tested with `ExecutorService` + `CountDownLatch` |
| Static members & static block | `Constants` static initialiser, `AIHelper` keyword table |

## Deliverables checklist

| Deliverable | Status |
|---|---|
| Complete Java source code | done: `src/main/java/com/airtribe/meditrack` |
| README with setup, usage, demo and sample outputs | done: this file |
| `docs/JVM_Report.md`, `docs/Setup_Instructions.md`, `docs/Design_Decisions.md` | done |
| `TestRunner.java` manual tests | done: 99 tests + CLI end-to-end script |
| UML class diagram (optional) | done: [docs/UML_Class_Diagram.md](docs/UML_Class_Diagram.md) (Mermaid) |
| JavaDoc HTML (bonus) | done: `docs/javadoc/index.html` (regenerate with `scripts/javadoc.ps1` / `.sh`) |
| Readable commits & branches | done locally: one branch per layer, merged into `main` with `--no-ff`, and every commit compiles. Pushing to GitHub: see [Setup_Instructions.md](docs/Setup_Instructions.md#publishing-to-github) |
| 2-3 minute walkthrough video (optional) | to do by the author: suggested script in [Setup_Instructions.md](docs/Setup_Instructions.md#walkthrough-video-script) |
