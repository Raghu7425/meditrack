# Design Decisions

The main design choices in MediTrack, the reasons for them and the alternatives considered.

## 1. Package structure

The project follows the package layout given in the assignment, with one deviation and a few additions.

| Package | Responsibility |
|---|---|
| `com.airtribe.meditrack` | `Main`: console UI and composition root |
| `constants` | `Constants`: every tunable value in one place |
| `entity` | domain model: `Person`, `Doctor`, `Patient`, `Appointment`, `Bill`, `BillSummary`, enums |
| `service` | business rules: one service per responsibility |
| `service.billing` | pricing strategies and `BillFactory` |
| `util` | stateless helpers and infrastructure: validation, dates, CSV, IDs, `DataStore<T>`, serialization, `AIHelper` |
| `exception` | custom exceptions |
| `interfaces` | contracts: `Searchable<T>`, `Payable`, `Identifiable`, `AppointmentObserver`, `BillingStrategy` |
| `test` | `TestRunner` (manual tests, no JUnit) |

**`interface` became `interfaces`.** `interface` is a reserved word in Java, so
`package com.airtribe.meditrack.interface;` is a compile error. `interfaces` is the closest legal name.

**Additions beyond the suggested files**, each for a reason:

- `BillingService`: billing has different rules and reasons to change than scheduling, so it is not part of `AppointmentService` (Single Responsibility).
- `AnalyticsService`: read-only reporting kept away from the services that change data.
- `PersistenceService`: maps entities to and from CSV rows. `CSVUtil` stays a generic CSV reader/writer that knows nothing about patients.
- `NotificationService`: the concrete Observer.
- `service.billing.*`: the Strategy and Factory implementations.
- `SerializationUtil`: binary backup with a safe deserialization filter.
- `Identifiable`, `AppointmentObserver`, `BillingStrategy`: extra contracts needed by the generic store and the patterns.
- Enums `Specialization`, `AppointmentStatus`, `PaymentMethod`.

## 2. Layering and dependency direction

```text
Main (UI)  -->  service  -->  entity
   |              |   \-->  util, interfaces, exception
   '--------------'
```

- `Main` only reads input, calls a service and prints. No business rule lives in the UI: for example, "a doctor with appointments cannot be deleted" is `AppointmentService.ensureCanBeDeleted`.
- Services receive their dependencies through **constructors** (`DataStore`s, other services, `IdGenerator`). `Main` is the single place that wires them together, and tests build fresh, isolated clinics the same way.
- `util` never depends on `service`. For example, `AIHelper.suggestNextSlot` takes a `Predicate<LocalDateTime> isFree` instead of calling `AppointmentService`, so the helper stays reusable and testable without a clinic.

## 3. OOP

| Pillar | Decision |
|---|---|
| **Encapsulation** | All fields are `private`. Setters validate through `Validator`, so an object can never hold an invalid name, age, phone, email or fee. `getMedicalHistory()` returns an unmodifiable view, so callers cannot bypass `addMedicalHistory`. |
| **Inheritance** | `Doctor` and `Patient` extend the abstract `Person`, which owns identity and contact details. Constructors chain with `super(...)` and `this(...)`. |
| **Abstraction** | `Person` is abstract with abstract `getRole()` and `describeRoleDetails()`. Callers such as `Main.printPeople(List<? extends Person>)` work with `Person` only. |
| **Polymorphism** | *Runtime*: `toDisplayString()` (a template method) calls the overridden `describeRoleDetails()`; `BillingStrategy.calculateDiscount` dispatches to the chosen strategy. *Compile time*: `PatientService.search(String)`, `search(int)`, `search(int, int)` and `AIHelper.analyzeSymptoms(String)` / `(String, int)` are overloads. |

**No "this-escape" in constructors.** Constructors only call `final` methods or assign fields directly, so a
subclass can never run code against a half-built object. Javac's `-Xlint:this-escape` reported this during
development; it was fixed rather than suppressed (the minimum age is now a constructor parameter and setters
are `final`), and the build has zero lint warnings.

## 4. SOLID

| Principle | How it shows up |
|---|---|
| **S**ingle responsibility | Separate services for patients, doctors, appointments, billing, analytics, persistence and notifications. `CSVUtil` only does CSV, `PersistenceService` only maps entities. |
| **O**pen/closed | A new discount is a new `BillingStrategy` class plus one line in `BillFactory`. A new reaction to bookings (email, audit log) is a new `AppointmentObserver`. `AppointmentService` and `Bill` stay unchanged. |
| **L**iskov substitution | Any `Person` subtype works wherever a `Person` is expected (every person has a validated ID, name and contact details), and any `BillingStrategy` wherever a strategy is expected. The one rule that differs, a doctor's higher minimum age, is not hidden: callers can query it with `Person.getMinimumAge()` instead of assuming 0. |
| **I**nterface segregation | Small, focused interfaces: `Identifiable` (1 method), `Payable` (3 + default), `Searchable<T>` (1 + defaults), `AppointmentObserver` (1). |
| **D**ependency inversion | Services depend on abstractions such as `DataStore<T>`, `AppointmentObserver` and `BillingStrategy`, injected through constructors. `AppointmentService` knows observers only through the interface. |

## 5. Design patterns

| Pattern | Where | Why |
|---|---|---|
| **Singleton** | `IdGenerator` (holder idiom) | One source of IDs for the whole application. The holder idiom is lazy and thread-safe through JVM class-initialisation rules, without locking. |
| **Factory** | `BillFactory.createBill` | Hides which pricing strategy applies and how a `Bill` is assembled (fee, discount, tax). |
| **Strategy** | `BillingStrategy` + `Standard`, `SeniorCitizen`, `FollowUp` | Pricing rules vary independently of billing. `PercentageDiscountStrategy` removes duplicated arithmetic. |
| **Observer** | `AppointmentObserver` / `NotificationService` | Decouples "an appointment changed" from "tell someone". A failing observer is caught so it cannot undo a booking. |
| **Builder** | `Bill.Builder` | A bill has 15 fields; named chained setters are readable, and `build()` validates everything at once. |
| **Template Method** | `Person.toDisplayString()` | Fixed table layout; subclasses provide only their details. |

## 6. Business rules (decisions and reasons)

| Rule | Reason |
|---|---|
| Clinic hours 09:00-18:00, 30-minute slots, start times on :00/:30, at most 90 days ahead | Keeps scheduling simple and makes "next free slot" computable. All values are in `Constants`. |
| A doctor **and** a patient can each have only one active appointment per slot | Prevents double booking from both sides. Overlap uses intervals (`overlaps(start, end)`), not just equal start times, so it stays correct if the slot length changes. |
| On a clash, the error names the next free slot | Turns an error into a useful suggestion. |
| States: `CONFIRMED -> CANCELLED / COMPLETED` (final states); reschedule keeps `CONFIRMED` | A simple state machine enforced inside `Appointment`, so no service can bypass it. |
| Bills only for `COMPLETED` appointments, one bill per appointment | Avoids billing a visit that did not happen and double charging. |
| Discounts: senior citizen (60+) 20%, follow-up with the same doctor within 30 days 30%. Only the **best single** discount applies, then 5% tax on the discounted fee | Discounts do not stack. Choosing the max via `Stream.max` keeps the rule in one line. |
| Money is `BigDecimal` with scale 2, `HALF_UP` rounding | `double` cannot represent 0.1 exactly; money must be exact. |
| Bill total is always derived (`fee - discount + tax`), never stored independently | A bill can never be internally inconsistent, even when loaded from an edited CSV. |
| Unique phone number per patient and per doctor | Simple duplicate-registration guard. |
| Patients and doctors with any appointment cannot be deleted | Saved appointments and bills must never point to a missing person (medical records are retained). |
| Validation happens **before** an ID is generated | Rejected input does not leave gaps in the ID sequence. |
| IDs are case-insensitive on input (`p001` finds `P001`) | Friendlier console input. |

## 7. Exceptions

| Exception | Type | Why |
|---|---|---|
| `AppointmentNotFoundException` | **checked** (`extends Exception`) | An unknown appointment ID typed by a user is an expected, recoverable situation. The compiler forces every caller of cancel / reschedule / complete / generateBill to handle it. |
| `InvalidDataException` | **unchecked** (`extends RuntimeException`) | Validation can fail almost anywhere (constructors, setters, parsing). Declaring it everywhere would add noise without forcing any useful decision. |

- **Exception chaining**: `InvalidDataException(message, cause)` keeps the root cause, for example the `DateTimeParseException` behind "Invalid date/time", or the `NumberFormatException` behind "Age must be a whole number".
- **One handler in the UI**: `Main.execute` turns expected errors into `Error: <message>` and keeps the menu running. A catch-all reports anything unexpected instead of crashing.
- **Lenient loading**: a bad CSV row becomes a warning ("patients.csv record 2 skipped: ...") instead of aborting the whole load. The files are parsed completely before the in-memory data is replaced, so an I/O error never leaves the application half-loaded.

## 8. Collections and generics

| Choice | Reason |
|---|---|
| `DataStore<T extends Identifiable>` | One generic repository for four entity types. The bound lets it read IDs. Wildcards (`Collection<? extends T>`, `Predicate<? super T>`) make the API flexible. |
| `ConcurrentHashMap` inside `DataStore` | O(1) lookup by ID and thread-safe without external locking. |
| Lists returned sorted by numeric ID (`IdGenerator.ID_ORDER`) and unmodifiable (`Stream.toList()`) | Stable output and no accidental modification by callers. `ID_ORDER` puts `P999` before `P1000`, which plain string order gets wrong. |
| `EnumMap` for per-status and per-specialization statistics | Compact, ordered by enum declaration. |
| `TreeMap` for "appointments per doctor" | Sorted report output. |
| `CopyOnWriteArrayList` for observers | Iteration-heavy, rarely modified, never throws `ConcurrentModificationException`. |
| `Comparable` on `Appointment` (chronological) plus `Comparator`s elsewhere | Natural order where there is an obvious one, explicit comparators for alternative orders (fee, experience, name). |

## 9. Immutability and cloning

- **`BillSummary`** is fully immutable: `final` class, `private final` fields, no setters, immutable field types, a defensive copy of the list (`List.copyOf`), and `withPaid(...)` returns a new instance. It can be shared between threads and taken as a snapshot: a summary taken before payment still says "UNPAID" afterwards.
- **`Patient.clone()` is deep**: the medical-history list is copied, so changing the clone never changes the original. `shallowCopy()` exists only to demonstrate the difference in tests.
- **`Appointment.clone()` is deep**: patient and doctor are cloned too. `Doctor.clone()` can stay shallow because all its fields are immutable, and it only narrows the return type (covariant return).
- `Cloneable` is used because the assignment asks for it. In new code a copy constructor or immutable type would usually be preferred, which is why `BillSummary` takes that route.

## 10. Persistence

| Option | Decision |
|---|---|
| **CSV** (primary) | Human-readable, editable in a spreadsheet, robust to code changes. RFC-4180 quoting handles commas and quotes in names and reasons. Writes go to a temp file that is then moved over the target, so a crash cannot leave half a file. Multi-valued history uses `\|` as separator, which validation forbids inside an entry. |
| **Java serialization** (backup) | Demonstrates `Serializable`, `serialVersionUID` and object-graph preservation. It is a binary format tied to class versions, so it is used for backup/restore, not as the main store. Reading uses an **`ObjectInputFilter` allow-list** because deserializing untrusted data is a known attack vector. |
| Save points | On **exit** (and when input ends), plus on demand from the Data menu. `--loadData` loads at start-up. |
| ID continuity | After loading, `IdGenerator.syncWith` moves each counter past the highest loaded ID, so new IDs never collide. |

## 11. Concurrency

The console UI is single-threaded, but the services are written to be safe if used from several threads
(for example by a future web front end), and the tests prove it:

- **Check-then-act is atomic**: `bookAppointment`, `rescheduleAppointment`, `cancelAppointment` and `completeAppointment` are `synchronized`, so "is the slot free?" and "take the slot" cannot interleave between threads. 16 threads racing for one slot: exactly one wins.
- **`Bill.pay` is `synchronized`**: 8 threads paying one bill produce exactly one payment.
- **Lock-free IDs**: `AtomicInteger` per prefix; 2,000 IDs from 8 threads are all unique.
- Coarse locking on the service was chosen over per-doctor locks for simplicity. Contention is negligible for a clinic. Finer-grained locks would be the next step if this became a hot path.

## 12. AI helper

`AIHelper` is deliberately **rule-based** (keyword patterns per specialization, a list of urgent symptoms,
age-based pediatric routing) rather than calling an external AI service:

- explainable and deterministic, so it can be unit tested;
- works offline with no API keys or personal data leaving the machine;
- clearly labelled in the UI as *"suggestions only, not a medical diagnosis"*.

Whole-word regular expressions with optional plurals (`rash`/`rashes`) avoid false hits such as "early"
matching "ear". The interface (`analyzeSymptoms`, `recommendDoctors`, `suggestNextSlot`) would allow a model-based
implementation to replace it later without changing `Main`.

## 13. Testing approach

- `TestRunner` is a small hand-written framework (`test`, `check`, `checkEquals`, `checkThrows`...) because the assignment rules out JUnit. It returns exit code 1 on any failure so scripts and CI can depend on it.
- Each test builds an isolated clinic and resets the ID generator, so tests do not depend on each other's order (except the explicit "restart with `--loadData`" scenario, which continues the previous end-to-end test by design).
- `Main` accepts any `InputStream` / `PrintStream`, so the **real menus** are tested end-to-end with scripted input. `scripts/test.*` additionally run the real `java` process twice to check persistence across JVM restarts.
- Test quality was checked with deliberately broken copies of the code (no booking lock, wrong tax rate, shallow clone, no clash check, no ID resync). Each was caught by at least one test.

## 14. Trade-offs and possible extensions

| Limitation | Possible extension |
|---|---|
| In-memory store with CSV files; not for many concurrent users | Replace `DataStore` with a JDBC-backed repository behind the same methods |
| Fixed clinic hours for every doctor | Per-doctor schedules and leave days |
| Simulated SMS | A real gateway behind a new `AppointmentObserver` |
| Doctor fee changes affect future bills only (bills store the fee at billing time) | Fee history with effective dates |
| Coarse `synchronized` locking | Per-doctor locks or optimistic concurrency |
