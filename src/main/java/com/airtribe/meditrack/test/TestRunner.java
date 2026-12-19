package com.airtribe.meditrack.test;

import com.airtribe.meditrack.Main;
import com.airtribe.meditrack.entity.Appointment;
import com.airtribe.meditrack.entity.AppointmentStatus;
import com.airtribe.meditrack.entity.Bill;
import com.airtribe.meditrack.entity.BillSummary;
import com.airtribe.meditrack.entity.Doctor;
import com.airtribe.meditrack.entity.Patient;
import com.airtribe.meditrack.entity.PaymentMethod;
import com.airtribe.meditrack.entity.Person;
import com.airtribe.meditrack.entity.Specialization;
import com.airtribe.meditrack.exception.AppointmentNotFoundException;
import com.airtribe.meditrack.exception.InvalidDataException;
import com.airtribe.meditrack.interfaces.AppointmentObserver;
import com.airtribe.meditrack.service.AnalyticsService;
import com.airtribe.meditrack.service.AppointmentService;
import com.airtribe.meditrack.service.BillingService;
import com.airtribe.meditrack.service.DoctorService;
import com.airtribe.meditrack.service.PatientService;
import com.airtribe.meditrack.service.PersistenceService;
import com.airtribe.meditrack.util.AIHelper;
import com.airtribe.meditrack.util.CSVUtil;
import com.airtribe.meditrack.util.DataStore;
import com.airtribe.meditrack.util.DateUtil;
import com.airtribe.meditrack.util.IdGenerator;
import com.airtribe.meditrack.util.SerializationUtil;
import com.airtribe.meditrack.util.Validator;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InvalidClassException;
import java.io.PrintStream;
import java.math.BigDecimal;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

/**
 * Manual test runner: plain Java, no JUnit.
 *
 * <p>Each test is a lambda passed to {@link #test(String, TestBody)}; a failed check throws
 * {@link AssertionError}, which is counted and reported, and the run continues. The process
 * exits with status 0 when all tests pass and 1 otherwise, so scripts and CI can rely on it.</p>
 *
 * <p>Coverage goes from utilities and entities through services, persistence and concurrency
 * up to <b>end-to-end</b> tests that drive the real console menus of {@link Main} with scripted
 * keyboard input and check the printed output and the files written to disk.</p>
 *
 * <pre>java -cp out com.airtribe.meditrack.test.TestRunner</pre>
 */
public final class TestRunner {

    @FunctionalInterface
    private interface TestBody {
        void run() throws Exception;
    }

    private int passed;
    private int failed;
    private final List<String> failures = new ArrayList<>();
    private final List<Path> tempDirs = new ArrayList<>();
    private String currentGroup = "";
    private int phoneCounter;
    private Path endToEndDataDir;

    /**
     * Runs every test and exits with 0 (all passed) or 1 (something failed).
     *
     * @param args ignored
     */
    public static void main(String[] args) {
        boolean success = new TestRunner().runAll();
        System.exit(success ? 0 : 1);
    }

    /**
     * Runs every test group and prints a summary.
     *
     * @return {@code true} if every test passed
     */
    public boolean runAll() {
        long start = System.nanoTime();
        System.out.println("MediTrack TestRunner - manual tests (no JUnit)");
        try {
            validatorTests();
            dateUtilTests();
            csvUtilTests();
            idGeneratorTests();
            dataStoreTests();
            entityTests();
            patientServiceTests();
            doctorServiceTests();
            appointmentServiceTests();
            concurrencyTests();
            billingTests();
            aiHelperTests();
            analyticsTests();
            persistenceTests();
            endToEndTests();
        } finally {
            deleteTempDirs();
            IdGenerator.getInstance().reset();
        }
        long millis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
        System.out.println();
        System.out.println("=".repeat(60));
        System.out.printf("RESULT: %d passed, %d failed, %d total (%d ms)%n", passed, failed, passed + failed, millis);
        if (!failures.isEmpty()) {
            System.out.println("Failures:");
            failures.forEach(f -> System.out.println("  - " + f));
        }
        System.out.println(failed == 0 ? "ALL TESTS PASSED" : "SOME TESTS FAILED");
        return failed == 0;
    }

    // ================================================================== framework

    private void group(String name) {
        currentGroup = name;
        System.out.println();
        System.out.println("== " + name + " ==");
    }

    private void test(String name, TestBody body) {
        IdGenerator.getInstance().reset(); // every test starts from P001 / D001 / A001 / B001
        try {
            body.run();
            passed++;
            System.out.println("  [PASS] " + name);
        } catch (Throwable t) {
            failed++;
            String message = t.getClass().getSimpleName() + ": " + t.getMessage();
            failures.add(currentGroup + " > " + name + " -> " + message);
            System.out.println("  [FAIL] " + name + " -> " + message);
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    private static void checkEquals(Object expected, Object actual, String what) {
        if (!Objects.equals(expected, actual)) {
            throw new AssertionError(what + ": expected <" + expected + "> but was <" + actual + ">");
        }
    }

    private static void checkAmount(String expected, BigDecimal actual, String what) {
        if (actual == null || new BigDecimal(expected).compareTo(actual) != 0) {
            throw new AssertionError(what + ": expected <" + expected + "> but was <" + actual + ">");
        }
    }

    private static void checkContains(String text, String fragment) {
        if (text == null || !text.contains(fragment)) {
            throw new AssertionError("expected text to contain <" + fragment + ">");
        }
    }

    private static <T extends Throwable> T checkThrows(Class<T> type, TestBody body) {
        try {
            body.run();
        } catch (Throwable t) {
            if (type.isInstance(t)) {
                return type.cast(t);
            }
            throw new AssertionError("expected " + type.getSimpleName() + " but got " + t, t);
        }
        throw new AssertionError("expected " + type.getSimpleName() + " to be thrown");
    }

    private Path tempDir() throws IOException {
        Path dir = Files.createTempDirectory("meditrack-test-");
        tempDirs.add(dir);
        return dir;
    }

    private void deleteTempDirs() {
        for (Path dir : tempDirs) {
            try (Stream<Path> paths = Files.walk(dir)) {
                paths.sorted(Comparator.reverseOrder()).forEach(path -> path.toFile().delete());
            } catch (IOException e) {
                System.out.println("  (could not delete temp dir " + dir + ")");
            }
        }
    }

    private String nextPhone() {
        return String.format("98%08d", ++phoneCounter);
    }

    private static LocalDateTime slot(int daysAhead, int hour, int minute) {
        return LocalDate.now().plusDays(daysAhead).atTime(hour, minute);
    }

    /** A fresh, fully wired clinic with empty stores. */
    private final class Clinic {
        final DataStore<Patient> patients = new DataStore<>("Patient");
        final DataStore<Doctor> doctors = new DataStore<>("Doctor");
        final DataStore<Appointment> appointments = new DataStore<>("Appointment");
        final DataStore<Bill> bills = new DataStore<>("Bill");
        final PatientService patientService = new PatientService(patients);
        final DoctorService doctorService = new DoctorService(doctors);
        final AppointmentService appointmentService = new AppointmentService(appointments, patientService, doctorService);
        final BillingService billingService = new BillingService(bills, appointmentService);
        final AnalyticsService analytics =
                new AnalyticsService(patientService, doctorService, appointmentService, billingService);

        Patient patient(String name, int age) {
            return patientService.registerPatient(name, age, nextPhone(), "", List.of());
        }

        Doctor doctor(String name, Specialization specialization, String fee, int experience) {
            return doctorService.registerDoctor(name, 30 + experience, nextPhone(), "", specialization,
                    new BigDecimal(fee), experience);
        }

        Appointment book(Patient patient, Doctor doctor, LocalDateTime when) {
            return appointmentService.bookAppointment(patient.getId(), doctor.getId(), when, "Check-up");
        }

        PersistenceService persistence(Path dir) {
            return new PersistenceService(dir, patients, doctors, appointments, bills);
        }
    }

    // ================================================================== utilities

    private void validatorTests() {
        group("Validator");
        test("valid name is trimmed and inner spaces collapsed",
                () -> checkEquals("Rahul Sharma", Validator.validateName("  Rahul   Sharma "), "name"));
        test("name with digits is rejected", () -> checkThrows(InvalidDataException.class, () -> Validator.validateName("R2D2")));
        test("blank name is rejected", () -> checkThrows(InvalidDataException.class, () -> Validator.validateName("   ")));
        test("age must be between the minimum and 120", () -> {
            checkThrows(InvalidDataException.class, () -> Validator.validateAge(-1, 0));
            checkThrows(InvalidDataException.class, () -> Validator.validateAge(121, 0));
            checkThrows(InvalidDataException.class, () -> Validator.validateAge(20, 21));
            checkEquals(0, Validator.validateAge(0, 0), "newborn age");
        });
        test("phone accepts separators and a country code", () -> {
            checkEquals("9876543210", Validator.validatePhone("98765-43210"), "hyphenated");
            checkEquals("+919876543210", Validator.validatePhone("+91 9876543210"), "country code");
        });
        test("short or alphabetic phone is rejected", () -> {
            checkThrows(InvalidDataException.class, () -> Validator.validatePhone("12345"));
            checkThrows(InvalidDataException.class, () -> Validator.validatePhone("98765abcde"));
        });
        test("email is optional, normalised and validated", () -> {
            checkEquals("", Validator.validateEmail("  "), "blank email");
            checkEquals("a.b@example.com", Validator.validateEmail(" A.B@Example.com "), "normalised email");
            checkThrows(InvalidDataException.class, () -> Validator.validateEmail("bad@"));
        });
        test("fee must be positive, capped and scaled to 2 decimals", () -> {
            checkEquals(new BigDecimal("500.00"), Validator.validateFee(new BigDecimal("500")), "scaled fee");
            checkThrows(InvalidDataException.class, () -> Validator.validateFee(BigDecimal.ZERO));
            checkThrows(InvalidDataException.class, () -> Validator.validateFee(new BigDecimal("-10")));
            checkThrows(InvalidDataException.class, () -> Validator.validateFee(new BigDecimal("100000.01")));
        });
        test("experience must be plausible for the doctor's age", () -> {
            checkEquals(10, Validator.validateExperience(10, 40), "plausible");
            checkThrows(InvalidDataException.class, () -> Validator.validateExperience(25, 40));
        });
        test("parseInt chains NumberFormatException as the cause", () -> {
            InvalidDataException e = checkThrows(InvalidDataException.class, () -> Validator.parseInt("abc", "Age"));
            check(e.getCause() instanceof NumberFormatException, "cause should be NumberFormatException");
            checkContains(e.getMessage(), "Age must be a whole number");
        });
        test("appointment time: future, clinic hours, slot boundary, booking window", () -> {
            LocalDateTime now = LocalDateTime.of(2030, 1, 1, 8, 0);
            LocalDateTime valid = LocalDateTime.of(2030, 1, 2, 10, 0);
            checkEquals(valid, Validator.validateAppointmentTime(valid, now), "valid slot");
            checkThrows(InvalidDataException.class, () -> Validator.validateAppointmentTime(LocalDateTime.of(2029, 12, 31, 10, 0), now));
            checkThrows(InvalidDataException.class, () -> Validator.validateAppointmentTime(LocalDateTime.of(2030, 1, 2, 8, 30), now));
            checkThrows(InvalidDataException.class, () -> Validator.validateAppointmentTime(LocalDateTime.of(2030, 1, 2, 18, 0), now));
            checkThrows(InvalidDataException.class, () -> Validator.validateAppointmentTime(LocalDateTime.of(2030, 1, 2, 10, 15), now));
            checkThrows(InvalidDataException.class, () -> Validator.validateAppointmentTime(now.plusDays(91).withHour(10), now));
        });
        test("medical history entry must not contain the list separator",
                () -> checkThrows(InvalidDataException.class, () -> Validator.validateMedicalHistoryEntry("Asthma|Flu")));
        test("blank reason becomes the default reason",
                () -> checkEquals("General consultation", Validator.validateReason("  "), "reason"));
    }

    private void dateUtilTests() {
        group("DateUtil");
        test("parse and format round trip", () -> {
            LocalDateTime parsed = DateUtil.parseDateTime("2030-05-17 14:30");
            checkEquals(LocalDateTime.of(2030, 5, 17, 14, 30), parsed, "parsed");
            checkEquals("2030-05-17 14:30", DateUtil.format(parsed), "formatted");
        });
        test("bad format is wrapped with the parse exception as cause", () -> {
            InvalidDataException e = checkThrows(InvalidDataException.class, () -> DateUtil.parseDateTime("17/05/2030 2pm"));
            check(e.getCause() instanceof DateTimeParseException, "cause should be DateTimeParseException");
        });
        test("STRICT parsing rejects impossible dates",
                () -> checkThrows(InvalidDataException.class, () -> DateUtil.parseDateTime("2030-02-30 10:00")));
        test("nextSlot rounds up and respects clinic hours", () -> {
            LocalDate day = LocalDate.of(2030, 3, 4);
            checkEquals(day.atTime(10, 30), DateUtil.nextSlot(day.atTime(10, 7)), "10:07");
            checkEquals(day.atTime(10, 30), DateUtil.nextSlot(day.atTime(10, 30)), "10:30 exact");
            checkEquals(day.atTime(11, 0), DateUtil.nextSlot(day.atTime(10, 30, 15)), "10:30:15");
            checkEquals(day.atTime(9, 0), DateUtil.nextSlot(day.atTime(7, 0)), "before opening");
            checkEquals(day.plusDays(1).atTime(9, 0), DateUtil.nextSlot(day.atTime(17, 45)), "after last slot");
        });
        test("clinic hours and slot alignment checks", () -> {
            LocalDate day = LocalDate.of(2030, 3, 4);
            check(DateUtil.isWithinClinicHours(day.atTime(9, 0)), "09:00 is open");
            check(DateUtil.isWithinClinicHours(day.atTime(17, 30)), "17:30 is the last slot");
            check(!DateUtil.isWithinClinicHours(day.atTime(8, 59)), "08:59 is closed");
            check(!DateUtil.isWithinClinicHours(day.atTime(17, 31)), "17:31 would end after closing");
            check(DateUtil.isSlotAligned(day.atTime(10, 30)), "10:30 aligned");
            check(!DateUtil.isSlotAligned(day.atTime(10, 20)), "10:20 not aligned");
        });
    }

    private void csvUtilTests() {
        group("CSVUtil");
        test("escape quotes only when needed", () -> {
            checkEquals("plain", CSVUtil.escape("plain"), "plain");
            checkEquals("\"a,b\"", CSVUtil.escape("a,b"), "comma");
            checkEquals("\"say \"\"hi\"\"\"", CSVUtil.escape("say \"hi\""), "quotes");
            checkEquals("", CSVUtil.escape(null), "null");
        });
        test("parseLine handles quotes, doubled quotes and empty fields", () -> {
            String[] fields = CSVUtil.parseLine("a,\"b,c\",\"d \"\"q\"\"\",");
            checkEquals(Arrays.asList("a", "b,c", "d \"q\"", ""), Arrays.asList(fields), "fields");
        });
        test("toLine and parseLine are inverse operations", () -> {
            String[] original = {"O'Brien, Jr.", "line \"quoted\"", "", "x|y"};
            checkEquals(Arrays.asList(original), Arrays.asList(CSVUtil.parseLine(CSVUtil.toLine(original))), "round trip");
        });
        test("write then read skips the header", () -> {
            Path file = tempDir().resolve("nested/people.csv");
            CSVUtil.write(file, new String[]{"id", "name"}, List.of(new String[]{"1", "Ann, B"}, new String[]{"2", "Cy"}));
            List<String[]> rows = CSVUtil.read(file);
            checkEquals(2, rows.size(), "row count");
            checkEquals("Ann, B", rows.get(0)[1], "quoted value");
        });
        test("reading a missing file returns no rows",
                () -> checkEquals(0, CSVUtil.read(tempDir().resolve("missing.csv")).size(), "rows"));
        test("unterminated quote is reported",
                () -> checkThrows(InvalidDataException.class, () -> CSVUtil.parseLine("a,\"broken")));
    }

    private void idGeneratorTests() {
        group("IdGenerator (Singleton)");
        test("getInstance always returns the same object",
                () -> check(IdGenerator.getInstance() == IdGenerator.getInstance(), "same instance"));
        test("IDs are zero-padded and independent per prefix", () -> {
            IdGenerator ids = IdGenerator.getInstance();
            checkEquals("P001", ids.nextPatientId(), "first patient");
            checkEquals("P002", ids.nextPatientId(), "second patient");
            checkEquals("D001", ids.nextDoctorId(), "first doctor");
            checkEquals("A001", ids.nextAppointmentId(), "first appointment");
            checkEquals("B001", ids.nextBillId(), "first bill");
        });
        test("syncWith moves past existing IDs and never backwards", () -> {
            IdGenerator ids = IdGenerator.getInstance();
            ids.syncWith("P", List.of("P007", "P012", "D999", "Pabc"));
            checkEquals("P013", ids.nextPatientId(), "after sync");
            ids.syncWith("P", List.of("P003"));
            checkEquals("P014", ids.nextPatientId(), "lower sync ignored");
        });
        test("2000 IDs generated on 8 threads are all unique", () -> {
            ExecutorService pool = Executors.newFixedThreadPool(8);
            try {
                List<Callable<String>> tasks = Collections.nCopies(2000, () -> IdGenerator.getInstance().nextPatientId());
                Set<String> unique = new HashSet<>();
                for (Future<String> future : pool.invokeAll(tasks)) {
                    unique.add(future.get());
                }
                checkEquals(2000, unique.size(), "unique IDs");
                checkEquals(2000, IdGenerator.getInstance().currentValue("P"), "counter");
            } finally {
                pool.shutdownNow();
            }
        });
        test("ID_ORDER sorts numerically (P999 before P1000)", () -> {
            List<String> ids = new ArrayList<>(List.of("P1000", "P999", "P002"));
            ids.sort(IdGenerator.ID_ORDER);
            checkEquals(List.of("P002", "P999", "P1000"), ids, "order");
        });
    }

    private void dataStoreTests() {
        group("DataStore<T> (generics)");
        test("add, findById, contains, remove", () -> {
            DataStore<Patient> store = new DataStore<>("Patient");
            Patient patient = new Patient("P001", "Ann Lee", 30, nextPhone(), "");
            store.add(patient);
            check(store.findById("P001").orElseThrow() == patient, "found same instance");
            check(store.contains("P001"), "contains");
            check(store.findById("P404").isEmpty(), "missing ID gives empty Optional");
            check(store.remove("P001"), "removed");
            check(store.isEmpty(), "empty after removal");
        });
        test("adding a duplicate ID is rejected", () -> {
            DataStore<Patient> store = new DataStore<>("Patient");
            store.add(new Patient("P001", "Ann Lee", 30, nextPhone(), ""));
            checkThrows(InvalidDataException.class, () -> store.add(new Patient("P001", "Bob Ray", 40, nextPhone(), "")));
        });
        test("findAll is sorted by numeric ID and filters work", () -> {
            DataStore<Patient> store = new DataStore<>("Patient");
            store.add(new Patient("P1000", "Zed Last", 70, nextPhone(), ""));
            store.add(new Patient("P002", "Amy Two", 20, nextPhone(), ""));
            store.add(new Patient("P999", "Mia Nine", 65, nextPhone(), ""));
            checkEquals(List.of("P002", "P999", "P1000"), store.findAll().stream().map(Patient::getId).toList(), "order");
            checkEquals(2L, store.count(Patient::isSeniorCitizen), "seniors");
            checkEquals(List.of("P002"), store.findAll(p -> p.getAge() < 30).stream().map(Patient::getId).toList(), "filter");
        });
        test("returned lists are read-only", () -> {
            DataStore<Patient> store = new DataStore<>("Patient");
            store.add(new Patient("P001", "Ann Lee", 30, nextPhone(), ""));
            checkThrows(UnsupportedOperationException.class, () -> store.findAll().clear());
        });
    }

    // ================================================================== entities

    private void entityTests() {
        group("Entities (inheritance, polymorphism, cloning, immutability)");
        test("polymorphism: Person references dispatch to subclass behaviour", () -> {
            List<Person> people = List.of(
                    new Patient("P001", "Ann Lee", 70, nextPhone(), "", List.of("Asthma")),
                    new Doctor("D001", "Dr. Bo Kim", 40, nextPhone(), "", Specialization.ENT, new BigDecimal("300"), 10));
            checkEquals(List.of("Patient", "Doctor"), people.stream().map(Person::getRole).toList(), "roles");
            checkContains(people.get(0).toDisplayString(), "[Senior] Asthma");
            checkContains(people.get(1).toDisplayString(), "ENT");
        });
        test("doctor must be at least 21 with plausible experience", () -> {
            checkThrows(InvalidDataException.class,
                    () -> new Doctor("D001", "Dr. Young", 20, nextPhone(), "", Specialization.ENT, BigDecimal.TEN, 0));
            checkThrows(InvalidDataException.class,
                    () -> new Doctor("D001", "Dr. Fast", 30, nextPhone(), "", Specialization.ENT, BigDecimal.TEN, 15));
        });
        test("setters validate, so invalid state is impossible", () -> {
            Patient patient = new Patient("P001", "Ann Lee", 30, nextPhone(), "");
            checkThrows(InvalidDataException.class, () -> patient.setAge(200));
            checkEquals(30, patient.getAge(), "age unchanged");
        });
        test("Patient.clone() is deep; shallowCopy() shares the history list", () -> {
            Patient original = new Patient("P001", "Ann Lee", 30, nextPhone(), "", List.of("Asthma"));
            Patient deep = original.clone();
            deep.addMedicalHistory("Flu");
            checkEquals(List.of("Asthma"), original.getMedicalHistory(), "original after deep-copy change");
            Patient shallow = original.shallowCopy();
            shallow.addMedicalHistory("Migraine");
            checkEquals(List.of("Asthma", "Migraine"), original.getMedicalHistory(), "original after shallow-copy change");
            check(deep != original && deep.equals(original), "copy is a different object with the same identity");
        });
        test("Appointment.clone() deep-copies patient and doctor", () -> {
            Patient patient = new Patient("P001", "Ann Lee", 30, nextPhone(), "");
            Doctor doctor = new Doctor("D001", "Dr. Bo Kim", 40, nextPhone(), "", Specialization.ENT, new BigDecimal("300"), 10);
            Appointment original = new Appointment("A001", patient, doctor, slot(1, 10, 0), "Ear pain");
            Appointment copy = original.clone();
            check(copy.getPatient() != original.getPatient(), "patient was copied");
            check(copy.getDoctor() != original.getDoctor(), "doctor was copied");
            copy.getPatient().addMedicalHistory("Otitis");
            check(original.getPatient().getMedicalHistory().isEmpty(), "original patient unchanged");
            copy.cancel();
            checkEquals(AppointmentStatus.CONFIRMED, original.getStatus(), "original status unchanged");
        });
        test("appointment state machine rejects invalid transitions", () -> {
            Patient patient = new Patient("P001", "Ann Lee", 30, nextPhone(), "");
            Doctor doctor = new Doctor("D001", "Dr. Bo Kim", 40, nextPhone(), "", Specialization.ENT, new BigDecimal("300"), 10);
            Appointment appointment = new Appointment("A001", patient, doctor, slot(1, 10, 0), "");
            appointment.complete();
            checkThrows(InvalidDataException.class, appointment::cancel);
            checkThrows(InvalidDataException.class, () -> appointment.reschedule(slot(2, 10, 0)));
            checkThrows(InvalidDataException.class, appointment::complete);
        });
        test("appointments sort chronologically (Comparable)", () -> {
            Patient patient = new Patient("P001", "Ann Lee", 30, nextPhone(), "");
            Doctor doctor = new Doctor("D001", "Dr. Bo Kim", 40, nextPhone(), "", Specialization.ENT, new BigDecimal("300"), 10);
            List<Appointment> list = new ArrayList<>(List.of(
                    new Appointment("A002", patient, doctor, slot(2, 9, 0), ""),
                    new Appointment("A001", patient, doctor, slot(1, 15, 0), "")));
            Collections.sort(list);
            checkEquals(List.of("A001", "A002"), list.stream().map(Appointment::getId).toList(), "order");
        });
        test("BillSummary is immutable (defensive copy, read-only list, wither)", () -> {
            List<String> items = new ArrayList<>(List.of("Fee 100"));
            BillSummary summary = new BillSummary("B001", "Ann Lee", "Dr. Bo Kim", new BigDecimal("105.00"), false,
                    LocalDateTime.now(), items);
            items.add("sneaky change");
            checkEquals(1, summary.getLineItems().size(), "defensive copy");
            checkThrows(UnsupportedOperationException.class, () -> summary.getLineItems().add("x"));
            BillSummary paid = summary.withPaid(true);
            check(paid != summary && paid.isPaid() && !summary.isPaid(), "wither returns a new instance");
        });
        test("Bill.Builder derives the total and rejects bad amounts", () -> {
            Bill bill = Bill.builder().id("B001").appointmentId("A001").patientId("P001").patientName("Ann Lee")
                    .doctorId("D001").doctorName("Dr. Bo Kim").consultationFee(new BigDecimal("1000"))
                    .discount(new BigDecimal("200")).tax(new BigDecimal("40")).build();
            checkAmount("840.00", bill.getTotalAmount(), "total");
            checkThrows(InvalidDataException.class, () -> Bill.builder().id("B002").appointmentId("A001").patientId("P001")
                    .patientName("Ann").doctorId("D001").doctorName("Dr. X").consultationFee(BigDecimal.TEN)
                    .discount(new BigDecimal("20")).build());
        });
        test("Specialization.fromString accepts number, constant and display name", () -> {
            checkEquals(Specialization.CARDIOLOGY, Specialization.fromString("2"), "by number");
            checkEquals(Specialization.GENERAL_MEDICINE, Specialization.fromString("general medicine"), "by display name");
            checkEquals(Specialization.ENT, Specialization.fromString("ent"), "by constant");
            checkThrows(InvalidDataException.class, () -> Specialization.fromString("astrology"));
            checkThrows(InvalidDataException.class, () -> Specialization.fromString("99"));
        });
    }

    // ================================================================== services

    private void patientServiceTests() {
        group("PatientService");
        test("register assigns sequential IDs", () -> {
            Clinic clinic = new Clinic();
            checkEquals("P001", clinic.patient("Ann Lee", 30).getId(), "first");
            checkEquals("P002", clinic.patient("Bob Ray", 40).getId(), "second");
        });
        test("rejected input does not consume an ID", () -> {
            Clinic clinic = new Clinic();
            checkThrows(InvalidDataException.class, () -> clinic.patientService.registerPatient("Ann1", 30, nextPhone(), "", List.of()));
            checkEquals("P001", clinic.patient("Ann Lee", 30).getId(), "first valid ID");
        });
        test("duplicate phone number is rejected", () -> {
            Clinic clinic = new Clinic();
            clinic.patientService.registerPatient("Ann Lee", 30, "9000000001", "", List.of());
            checkThrows(InvalidDataException.class,
                    () -> clinic.patientService.registerPatient("Bob Ray", 40, "90000-00001", "", List.of()));
        });
        test("search overloads: keyword, exact age, age range", () -> {
            Clinic clinic = new Clinic();
            clinic.patient("Ann Lee", 30);
            clinic.patient("Annie Hall", 65);
            clinic.patient("Bob Ray", 30);
            checkEquals(2, clinic.patientService.search("ANN").size(), "keyword, case-insensitive");
            checkEquals(1, clinic.patientService.search("P003").size(), "by ID");
            checkEquals(2, clinic.patientService.search(30).size(), "exact age");
            checkEquals(1, clinic.patientService.search(60, 70).size(), "age range");
            check(clinic.patientService.searchFirst("bob").isPresent(), "default interface method");
            checkThrows(InvalidDataException.class, () -> clinic.patientService.search(50, 40));
        });
        test("lookups are case-insensitive and missing IDs fail clearly", () -> {
            Clinic clinic = new Clinic();
            clinic.patient("Ann Lee", 30);
            checkEquals("Ann Lee", clinic.patientService.getPatient(" p001 ").getName(), "lower-case lookup");
            checkThrows(InvalidDataException.class, () -> clinic.patientService.getPatient("P999"));
        });
        test("update contact keeps values given as null", () -> {
            Clinic clinic = new Clinic();
            Patient patient = clinic.patient("Ann Lee", 30);
            String oldPhone = patient.getPhone();
            clinic.patientService.updateContact("P001", null, "ann@example.com");
            checkEquals(oldPhone, patient.getPhone(), "phone kept");
            checkEquals("ann@example.com", patient.getEmail(), "email updated");
        });
        test("medical history can be added and patients removed", () -> {
            Clinic clinic = new Clinic();
            clinic.patient("Ann Lee", 30);
            clinic.patientService.addMedicalHistory("P001", "Asthma");
            checkEquals(List.of("Asthma"), clinic.patientService.getPatient("P001").getMedicalHistory(), "history");
            clinic.patientService.removePatient("P001");
            checkEquals(0, clinic.patientService.count(), "count after removal");
        });
        test("patients can be sorted by name", () -> {
            Clinic clinic = new Clinic();
            clinic.patient("zoe Park", 30);
            clinic.patient("Adam Smith", 30);
            checkEquals("Adam Smith", clinic.patientService.getPatientsSortedByName().get(0).getName(), "first by name");
        });
    }

    private void doctorServiceTests() {
        group("DoctorService");
        test("register, filter by specialization (most experienced first)", () -> {
            Clinic clinic = new Clinic();
            clinic.doctor("Dr. Junior Heart", Specialization.CARDIOLOGY, "500", 5);
            clinic.doctor("Dr. Senior Heart", Specialization.CARDIOLOGY, "900", 25);
            clinic.doctor("Dr. Skin", Specialization.DERMATOLOGY, "400", 8);
            List<Doctor> cardiologists = clinic.doctorService.search(Specialization.CARDIOLOGY);
            checkEquals(2, cardiologists.size(), "cardiologists");
            checkEquals("Dr. Senior Heart", cardiologists.get(0).getName(), "most experienced first");
        });
        test("keyword search covers specialization names", () -> {
            Clinic clinic = new Clinic();
            clinic.doctor("Dr. Heart", Specialization.CARDIOLOGY, "500", 5);
            checkEquals(1, clinic.doctorService.search("cardio").size(), "matched by specialization");
        });
        test("fee range and fee ordering", () -> {
            Clinic clinic = new Clinic();
            clinic.doctor("Dr. Expensive", Specialization.NEUROLOGY, "1500", 20);
            clinic.doctor("Dr. Cheap", Specialization.GENERAL_MEDICINE, "300", 5);
            clinic.doctor("Dr. Middle", Specialization.ENT, "700", 9);
            checkEquals(List.of("Dr. Cheap", "Dr. Middle"),
                    clinic.doctorService.searchByFeeRange(new BigDecimal("100"), new BigDecimal("800")).stream()
                            .map(Doctor::getName).toList(), "range");
            checkEquals("Dr. Cheap", clinic.doctorService.getDoctorsSortedByFee().get(0).getName(), "cheapest first");
        });
        test("consultation fee can be updated but not made invalid", () -> {
            Clinic clinic = new Clinic();
            clinic.doctor("Dr. Heart", Specialization.CARDIOLOGY, "500", 5);
            clinic.doctorService.updateConsultationFee("D001", new BigDecimal("650.5"));
            checkAmount("650.50", clinic.doctorService.getDoctor("D001").getConsultationFee(), "new fee");
            checkThrows(InvalidDataException.class, () -> clinic.doctorService.updateConsultationFee("D001", BigDecimal.ZERO));
        });
    }

    private void appointmentServiceTests() {
        group("AppointmentService");
        test("booking confirms, assigns an ID and notifies observers", () -> {
            Clinic clinic = new Clinic();
            List<String> events = new ArrayList<>();
            clinic.appointmentService.addObserver((event, a) -> events.add(event + ":" + a.getId()));
            Appointment appointment = clinic.book(clinic.patient("Ann Lee", 30),
                    clinic.doctor("Dr. Heart", Specialization.CARDIOLOGY, "500", 5), slot(1, 10, 0));
            checkEquals("A001", appointment.getId(), "ID");
            checkEquals(AppointmentStatus.CONFIRMED, appointment.getStatus(), "status");
            checkEquals(List.of("BOOKED:A001"), events, "events");
        });
        test("unknown patient or doctor is rejected", () -> {
            Clinic clinic = new Clinic();
            Doctor doctor = clinic.doctor("Dr. Heart", Specialization.CARDIOLOGY, "500", 5);
            Patient patient = clinic.patient("Ann Lee", 30);
            checkThrows(InvalidDataException.class,
                    () -> clinic.appointmentService.bookAppointment("P999", doctor.getId(), slot(1, 10, 0), ""));
            checkThrows(InvalidDataException.class,
                    () -> clinic.appointmentService.bookAppointment(patient.getId(), "D999", slot(1, 10, 0), ""));
        });
        test("past or misaligned times are rejected", () -> {
            Clinic clinic = new Clinic();
            Patient patient = clinic.patient("Ann Lee", 30);
            Doctor doctor = clinic.doctor("Dr. Heart", Specialization.CARDIOLOGY, "500", 5);
            checkThrows(InvalidDataException.class, () -> clinic.book(patient, doctor, slot(-1, 10, 0)));
            checkThrows(InvalidDataException.class, () -> clinic.book(patient, doctor, slot(1, 10, 10)));
            checkThrows(InvalidDataException.class, () -> clinic.book(patient, doctor, slot(1, 20, 0)));
        });
        test("double-booking a doctor fails and suggests the next free slot", () -> {
            Clinic clinic = new Clinic();
            Doctor doctor = clinic.doctor("Dr. Heart", Specialization.CARDIOLOGY, "500", 5);
            clinic.book(clinic.patient("Ann Lee", 30), doctor, slot(1, 10, 0));
            Patient other = clinic.patient("Bob Ray", 40);
            InvalidDataException e = checkThrows(InvalidDataException.class, () -> clinic.book(other, doctor, slot(1, 10, 0)));
            checkContains(e.getMessage(), "already booked");
            checkContains(e.getMessage(), "Next available slot: " + DateUtil.format(slot(1, 10, 30)));
        });
        test("a patient cannot be in two places at once", () -> {
            Clinic clinic = new Clinic();
            Patient patient = clinic.patient("Ann Lee", 30);
            clinic.book(patient, clinic.doctor("Dr. Heart", Specialization.CARDIOLOGY, "500", 5), slot(1, 10, 0));
            Doctor other = clinic.doctor("Dr. Skin", Specialization.DERMATOLOGY, "400", 8);
            checkThrows(InvalidDataException.class, () -> clinic.book(patient, other, slot(1, 10, 0)));
        });
        test("different doctors can see different patients in the same slot", () -> {
            Clinic clinic = new Clinic();
            clinic.book(clinic.patient("Ann Lee", 30), clinic.doctor("Dr. Heart", Specialization.CARDIOLOGY, "500", 5), slot(1, 10, 0));
            clinic.book(clinic.patient("Bob Ray", 40), clinic.doctor("Dr. Skin", Specialization.DERMATOLOGY, "400", 8), slot(1, 10, 0));
            checkEquals(2, clinic.appointmentService.count(), "appointments");
        });
        test("cancelling frees the slot", () -> {
            Clinic clinic = new Clinic();
            Doctor doctor = clinic.doctor("Dr. Heart", Specialization.CARDIOLOGY, "500", 5);
            Appointment first = clinic.book(clinic.patient("Ann Lee", 30), doctor, slot(1, 10, 0));
            clinic.appointmentService.cancelAppointment(first.getId());
            check(clinic.appointmentService.isDoctorAvailable(doctor.getId(), slot(1, 10, 0)), "slot free again");
            checkEquals("A002", clinic.book(clinic.patient("Bob Ray", 40), doctor, slot(1, 10, 0)).getId(), "rebooked");
        });
        test("rescheduling moves the slot and checks for clashes", () -> {
            Clinic clinic = new Clinic();
            Doctor doctor = clinic.doctor("Dr. Heart", Specialization.CARDIOLOGY, "500", 5);
            Appointment a1 = clinic.book(clinic.patient("Ann Lee", 30), doctor, slot(1, 10, 0));
            clinic.book(clinic.patient("Bob Ray", 40), doctor, slot(1, 11, 0));
            clinic.appointmentService.rescheduleAppointment("a001", slot(2, 14, 0));
            checkEquals(slot(2, 14, 0), a1.getDateTime(), "new time");
            check(clinic.appointmentService.isDoctorAvailable(doctor.getId(), slot(1, 10, 0)), "old slot freed");
            checkThrows(InvalidDataException.class, () -> clinic.appointmentService.rescheduleAppointment("A001", slot(1, 11, 0)));
        });
        test("completed appointments cannot be cancelled", () -> {
            Clinic clinic = new Clinic();
            Appointment a = clinic.book(clinic.patient("Ann Lee", 30),
                    clinic.doctor("Dr. Heart", Specialization.CARDIOLOGY, "500", 5), slot(1, 10, 0));
            clinic.appointmentService.completeAppointment(a.getId());
            checkThrows(InvalidDataException.class, () -> clinic.appointmentService.cancelAppointment(a.getId()));
        });
        test("unknown appointment ID throws the checked AppointmentNotFoundException", () -> {
            Clinic clinic = new Clinic();
            AppointmentNotFoundException e =
                    checkThrows(AppointmentNotFoundException.class, () -> clinic.appointmentService.getAppointment("A404"));
            checkEquals("A404", e.getAppointmentId(), "ID in exception");
            checkThrows(AppointmentNotFoundException.class, () -> clinic.appointmentService.cancelAppointment("A404"));
        });
        test("queries by patient, doctor, status and upcoming", () -> {
            Clinic clinic = new Clinic();
            Patient ann = clinic.patient("Ann Lee", 30);
            Doctor heart = clinic.doctor("Dr. Heart", Specialization.CARDIOLOGY, "500", 5);
            Doctor skin = clinic.doctor("Dr. Skin", Specialization.DERMATOLOGY, "400", 8);
            clinic.book(ann, heart, slot(2, 10, 0));
            Appointment early = clinic.book(ann, skin, slot(1, 10, 0));
            clinic.appointmentService.cancelAppointment(early.getId());
            checkEquals(List.of("A002", "A001"), clinic.appointmentService.getAppointmentsForPatient("P001").stream()
                    .map(Appointment::getId).toList(), "chronological");
            checkEquals(1, clinic.appointmentService.getAppointmentsForDoctor(heart.getId()).size(), "by doctor");
            checkEquals(1, clinic.appointmentService.getAppointmentsByStatus(AppointmentStatus.CANCELLED).size(), "by status");
            checkEquals(List.of("A001"), clinic.appointmentService.getUpcomingAppointments().stream()
                    .map(Appointment::getId).toList(), "upcoming excludes cancelled");
        });
        test("people with appointments cannot be deleted", () -> {
            Clinic clinic = new Clinic();
            Patient ann = clinic.patient("Ann Lee", 30);
            Doctor heart = clinic.doctor("Dr. Heart", Specialization.CARDIOLOGY, "500", 5);
            Appointment a = clinic.book(ann, heart, slot(1, 10, 0));
            checkContains(checkThrows(InvalidDataException.class,
                    () -> clinic.appointmentService.ensureCanBeDeleted("P001")).getMessage(), "active appointment");
            clinic.appointmentService.cancelAppointment(a.getId());
            checkContains(checkThrows(InvalidDataException.class,
                    () -> clinic.appointmentService.ensureCanBeDeleted("D001")).getMessage(), "past appointment");
            clinic.patient("Bob Ray", 40);
            clinic.appointmentService.ensureCanBeDeleted("P002"); // no appointments: allowed
        });
        test("next available slot skips booked slots", () -> {
            Clinic clinic = new Clinic();
            Doctor doctor = clinic.doctor("Dr. Heart", Specialization.CARDIOLOGY, "500", 5);
            clinic.book(clinic.patient("Ann Lee", 30), doctor, slot(1, 9, 0));
            clinic.book(clinic.patient("Bob Ray", 40), doctor, slot(1, 9, 30));
            checkEquals(slot(1, 10, 0), clinic.appointmentService.findNextAvailableSlot(doctor.getId(), slot(1, 9, 0)).orElseThrow(),
                    "next free slot");
        });
        test("observer events cover the whole life cycle", () -> {
            Clinic clinic = new Clinic();
            List<AppointmentObserver.Event> events = new ArrayList<>();
            clinic.appointmentService.addObserver((event, a) -> events.add(event));
            Doctor doctor = clinic.doctor("Dr. Heart", Specialization.CARDIOLOGY, "500", 5);
            Appointment a1 = clinic.book(clinic.patient("Ann Lee", 30), doctor, slot(1, 10, 0));
            clinic.appointmentService.rescheduleAppointment(a1.getId(), slot(1, 11, 0));
            clinic.appointmentService.completeAppointment(a1.getId());
            Appointment a2 = clinic.book(clinic.patient("Bob Ray", 40), doctor, slot(1, 12, 0));
            clinic.appointmentService.cancelAppointment(a2.getId());
            checkEquals(List.of(AppointmentObserver.Event.BOOKED, AppointmentObserver.Event.RESCHEDULED,
                    AppointmentObserver.Event.COMPLETED, AppointmentObserver.Event.BOOKED, AppointmentObserver.Event.CANCELLED),
                    events, "events");
        });
        test("a failing observer does not break booking", () -> {
            Clinic clinic = new Clinic();
            PrintStream originalErr = System.err;
            System.setErr(new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8));
            try {
                clinic.appointmentService.addObserver((event, a) -> {
                    throw new IllegalStateException("SMS gateway down");
                });
                clinic.book(clinic.patient("Ann Lee", 30), clinic.doctor("Dr. Heart", Specialization.CARDIOLOGY, "500", 5), slot(1, 10, 0));
            } finally {
                System.setErr(originalErr);
            }
            checkEquals(1, clinic.appointmentService.count(), "appointment stored");
        });
    }

    private void concurrencyTests() {
        group("Concurrency");
        test("only one of 16 simultaneous bookings for the same slot succeeds", () -> {
            Clinic clinic = new Clinic();
            Doctor doctor = clinic.doctor("Dr. Heart", Specialization.CARDIOLOGY, "500", 5);
            List<Patient> patients = new ArrayList<>();
            for (int i = 0; i < 16; i++) {
                patients.add(clinic.patient("Patient " + (char) ('A' + i), 30));
            }
            LocalDateTime when = slot(3, 11, 0);
            CountDownLatch startGate = new CountDownLatch(1);
            ExecutorService pool = Executors.newFixedThreadPool(16);
            try {
                List<Future<Boolean>> results = new ArrayList<>();
                for (Patient patient : patients) {
                    results.add(pool.submit(() -> {
                        startGate.await();
                        try {
                            clinic.appointmentService.bookAppointment(patient.getId(), doctor.getId(), when, "Race");
                            return true;
                        } catch (InvalidDataException e) {
                            return false;
                        }
                    }));
                }
                startGate.countDown();
                int successes = 0;
                for (Future<Boolean> result : results) {
                    if (result.get(10, TimeUnit.SECONDS)) {
                        successes++;
                    }
                }
                checkEquals(1, successes, "successful bookings");
                checkEquals(1, clinic.appointmentService.count(), "stored appointments");
            } finally {
                pool.shutdownNow();
            }
        });
        test("concurrent bookings of different slots all succeed with unique IDs", () -> {
            Clinic clinic = new Clinic();
            Doctor doctor = clinic.doctor("Dr. Heart", Specialization.CARDIOLOGY, "500", 5);
            List<Callable<String>> tasks = new ArrayList<>();
            for (int i = 0; i < 18; i++) {
                Patient patient = clinic.patient("Patient " + (char) ('A' + i), 30);
                LocalDateTime when = slot(2, 9, 0).plusMinutes(30L * i);
                tasks.add(() -> clinic.appointmentService.bookAppointment(patient.getId(), doctor.getId(), when, "").getId());
            }
            ExecutorService pool = Executors.newFixedThreadPool(6);
            try {
                Set<String> ids = new HashSet<>();
                for (Future<String> future : pool.invokeAll(tasks)) {
                    ids.add(future.get());
                }
                checkEquals(18, ids.size(), "unique appointment IDs");
            } finally {
                pool.shutdownNow();
            }
        });
        test("a bill can be paid only once even under contention", () -> {
            Clinic clinic = new Clinic();
            Appointment a = clinic.book(clinic.patient("Ann Lee", 30),
                    clinic.doctor("Dr. Heart", Specialization.CARDIOLOGY, "500", 5), slot(1, 10, 0));
            clinic.appointmentService.completeAppointment(a.getId());
            Bill bill = clinic.billingService.generateBill(a.getId());
            ExecutorService pool = Executors.newFixedThreadPool(8);
            try {
                List<Callable<Boolean>> payers = Collections.nCopies(8, () -> {
                    try {
                        bill.pay(PaymentMethod.CARD);
                        return true;
                    } catch (InvalidDataException e) {
                        return false;
                    }
                });
                long successes = 0;
                for (Future<Boolean> f : pool.invokeAll(payers)) {
                    if (f.get()) {
                        successes++;
                    }
                }
                checkEquals(1L, successes, "successful payments");
            } finally {
                pool.shutdownNow();
            }
        });
    }

    private void billingTests() {
        group("BillingService (Factory + Strategy)");
        test("standard bill: fee + 5% tax", () -> {
            Clinic clinic = new Clinic();
            Appointment a = clinic.book(clinic.patient("Ann Lee", 30),
                    clinic.doctor("Dr. Heart", Specialization.CARDIOLOGY, "500", 5), slot(1, 10, 0));
            clinic.appointmentService.completeAppointment(a.getId());
            Bill bill = clinic.billingService.generateBill(a.getId());
            checkEquals("B001", bill.getId(), "bill ID");
            checkAmount("0", bill.getDiscount(), "discount");
            checkAmount("25.00", bill.getTax(), "tax");
            checkAmount("525.00", bill.getTotalAmount(), "total");
            checkEquals("Standard", bill.getPricingPolicy(), "policy");
        });
        test("senior citizen gets 20% off before tax", () -> {
            Clinic clinic = new Clinic();
            Appointment a = clinic.book(clinic.patient("Old Timer", 65),
                    clinic.doctor("Dr. Heart", Specialization.CARDIOLOGY, "1000", 5), slot(1, 10, 0));
            clinic.appointmentService.completeAppointment(a.getId());
            Bill bill = clinic.billingService.generateBill(a.getId());
            checkAmount("200.00", bill.getDiscount(), "discount");
            checkAmount("40.00", bill.getTax(), "tax");
            checkAmount("840.00", bill.getTotalAmount(), "total");
            checkContains(bill.getPricingPolicy(), "Senior");
        });
        test("follow-up visit within 30 days gets 30% off; best discount wins", () -> {
            Clinic clinic = new Clinic();
            Patient senior = clinic.patient("Old Timer", 65);
            Doctor doctor = clinic.doctor("Dr. Heart", Specialization.CARDIOLOGY, "600", 5);
            Appointment first = clinic.book(senior, doctor, slot(1, 10, 0));
            Appointment second = clinic.book(senior, doctor, slot(5, 10, 0));
            clinic.appointmentService.completeAppointment(first.getId());
            clinic.appointmentService.completeAppointment(second.getId());
            checkEquals("Senior citizen 20%", clinic.billingService.generateBill(first.getId()).getPricingPolicy(), "first visit");
            Bill followUp = clinic.billingService.generateBill(second.getId());
            checkEquals("Follow-up visit 30%", followUp.getPricingPolicy(), "follow-up beats senior");
            checkAmount("180.00", followUp.getDiscount(), "discount");
            checkAmount("441.00", followUp.getTotalAmount(), "total");
        });
        test("only completed appointments can be billed, and only once", () -> {
            Clinic clinic = new Clinic();
            Appointment a = clinic.book(clinic.patient("Ann Lee", 30),
                    clinic.doctor("Dr. Heart", Specialization.CARDIOLOGY, "500", 5), slot(1, 10, 0));
            checkThrows(InvalidDataException.class, () -> clinic.billingService.generateBill(a.getId()));
            clinic.appointmentService.completeAppointment(a.getId());
            clinic.billingService.generateBill(a.getId());
            checkThrows(InvalidDataException.class, () -> clinic.billingService.generateBill(a.getId()));
            checkThrows(AppointmentNotFoundException.class, () -> clinic.billingService.generateBill("A404"));
        });
        test("paying sets status, method and zero amount due; paying twice fails", () -> {
            Clinic clinic = new Clinic();
            Appointment a = clinic.book(clinic.patient("Ann Lee", 30),
                    clinic.doctor("Dr. Heart", Specialization.CARDIOLOGY, "500", 5), slot(1, 10, 0));
            clinic.appointmentService.completeAppointment(a.getId());
            Bill bill = clinic.billingService.generateBill(a.getId());
            checkEquals("UNPAID", bill.getPaymentStatus(), "before payment");
            checkEquals(1, clinic.billingService.getUnpaidBills().size(), "unpaid list");
            clinic.billingService.payBill("b001", PaymentMethod.UPI);
            checkEquals("PAID", bill.getPaymentStatus(), "after payment");
            checkEquals(PaymentMethod.UPI, bill.getPaymentMethod(), "method");
            checkAmount("0", bill.getAmountDue(), "amount due");
            checkThrows(InvalidDataException.class, () -> clinic.billingService.payBill("B001", PaymentMethod.CASH));
            checkThrows(InvalidDataException.class, () -> PaymentMethod.fromString("bitcoin"));
        });
        test("bill summary is an immutable snapshot", () -> {
            Clinic clinic = new Clinic();
            Appointment a = clinic.book(clinic.patient("Ann Lee", 30),
                    clinic.doctor("Dr. Heart", Specialization.CARDIOLOGY, "500", 5), slot(1, 10, 0));
            clinic.appointmentService.completeAppointment(a.getId());
            clinic.billingService.generateBill(a.getId());
            BillSummary before = clinic.billingService.getBillSummary("B001");
            clinic.billingService.payBill("B001", PaymentMethod.CASH);
            check(!before.isPaid(), "earlier snapshot unchanged");
            check(clinic.billingService.getBillSummary("B001").isPaid(), "new snapshot paid");
            checkEquals(3, before.getLineItems().size(), "line items");
            checkContains(before.toDisplayString(), "INR 525.00 [UNPAID]");
        });
    }

    private void aiHelperTests() {
        group("AIHelper (rule-based symptom checker)");
        test("chest pain maps to cardiology and is urgent", () -> {
            AIHelper.SymptomAnalysis analysis = AIHelper.analyzeSymptoms("Sharp chest pain and palpitations");
            checkEquals(Specialization.CARDIOLOGY, analysis.primary(), "primary");
            check(analysis.urgent(), "urgent");
        });
        test("skin and joint symptoms map to the right specialty", () -> {
            checkEquals(Specialization.DERMATOLOGY, AIHelper.analyzeSymptoms("itchy rashes on both arms").primary(), "skin");
            checkEquals(Specialization.ORTHOPEDICS, AIHelper.analyzeSymptoms("swollen knee after a fall").primary(), "joint");
            check(!AIHelper.analyzeSymptoms("swollen knee after a fall").urgent(), "not urgent");
        });
        test("unknown symptoms fall back to general medicine", () -> {
            AIHelper.SymptomAnalysis analysis = AIHelper.analyzeSymptoms("feeling a bit off");
            checkEquals(List.of(Specialization.GENERAL_MEDICINE), analysis.recommendedSpecializations(), "fallback");
            checkContains(analysis.advice(), "No specific pattern");
        });
        test("whole-word matching avoids false hits ('early' is not 'ear')",
                () -> checkEquals(Specialization.GENERAL_MEDICINE, AIHelper.analyzeSymptoms("woke up early").primary(), "primary"));
        test("children are steered to pediatrics", () -> {
            AIHelper.SymptomAnalysis analysis = AIHelper.analyzeSymptoms("fever and cough", 6);
            checkEquals(List.of(Specialization.PEDIATRICS, Specialization.GENERAL_MEDICINE),
                    analysis.recommendedSpecializations(), "ranking");
        });
        test("blank symptoms are rejected", () -> checkThrows(InvalidDataException.class, () -> AIHelper.analyzeSymptoms(" ")));
        test("doctor recommendation: most experienced specialist, else general medicine", () -> {
            Clinic clinic = new Clinic();
            clinic.doctor("Dr. New Heart", Specialization.CARDIOLOGY, "500", 3);
            clinic.doctor("Dr. Old Heart", Specialization.CARDIOLOGY, "900", 30);
            clinic.doctor("Dr. Family", Specialization.GENERAL_MEDICINE, "300", 10);
            List<Doctor> heart = AIHelper.recommendDoctors(AIHelper.analyzeSymptoms("palpitations"), clinic.doctorService.getAllDoctors());
            checkEquals(List.of("Dr. Old Heart", "Dr. New Heart"), heart.stream().map(Doctor::getName).toList(), "cardiologists");
            List<Doctor> skin = AIHelper.recommendDoctors(AIHelper.analyzeSymptoms("acne"), clinic.doctorService.getAllDoctors());
            checkEquals(List.of("Dr. Family"), skin.stream().map(Doctor::getName).toList(), "fallback to GP");
        });
        test("slot suggestion skips busy slots and rolls over to the next day", () -> {
            LocalDate day = LocalDate.of(2030, 6, 3);
            Set<LocalDateTime> busy = Set.of(day.atTime(9, 0), day.atTime(9, 30), day.atTime(17, 30));
            checkEquals(day.atTime(10, 0), AIHelper.suggestNextSlot(day.atTime(8, 0), t -> !busy.contains(t)).orElseThrow(), "morning");
            checkEquals(day.plusDays(1).atTime(9, 0),
                    AIHelper.suggestNextSlot(day.atTime(17, 20), t -> !busy.contains(t)).orElseThrow(), "rollover");
            check(AIHelper.suggestNextSlot(day.atTime(9, 0), t -> false).isEmpty(), "no free slot");
        });
    }

    private void analyticsTests() {
        group("AnalyticsService (Streams)");
        test("counts, revenue, outstanding, averages and busiest doctor", () -> {
            Clinic clinic = new Clinic();
            Patient ann = clinic.patient("Ann Lee", 30);
            Patient old = clinic.patient("Old Timer", 70);
            Doctor heart = clinic.doctor("Dr. Heart", Specialization.CARDIOLOGY, "1000", 10);
            Doctor heart2 = clinic.doctor("Dr. Heart Two", Specialization.CARDIOLOGY, "600", 8);
            Doctor family = clinic.doctor("Dr. Family", Specialization.GENERAL_MEDICINE, "400", 5);
            Appointment a1 = clinic.book(ann, heart, slot(1, 10, 0));
            Appointment a2 = clinic.book(old, heart, slot(1, 11, 0));
            Appointment a3 = clinic.book(ann, family, slot(2, 10, 0));
            clinic.book(old, heart2, slot(3, 10, 0));
            clinic.appointmentService.cancelAppointment(a3.getId());
            clinic.appointmentService.completeAppointment(a1.getId());
            clinic.appointmentService.completeAppointment(a2.getId());
            clinic.billingService.generateBill(a1.getId());                       // 1050.00
            clinic.billingService.generateBill(a2.getId());                       // senior: 800 + 40 = 840.00
            clinic.billingService.payBill("B001", PaymentMethod.CARD);

            Map<AppointmentStatus, Long> byStatus = clinic.analytics.appointmentsByStatus();
            checkEquals(1L, byStatus.get(AppointmentStatus.CONFIRMED), "confirmed");
            checkEquals(1L, byStatus.get(AppointmentStatus.CANCELLED), "cancelled");
            checkEquals(2L, byStatus.get(AppointmentStatus.COMPLETED), "completed");
            checkEquals(Map.of("D001 Dr. Heart", 2L, "D002 Dr. Heart Two", 1L), clinic.analytics.appointmentsPerDoctor(),
                    "per doctor excludes cancelled");
            checkAmount("1050.00", clinic.analytics.totalRevenue(), "revenue");
            checkAmount("840.00", clinic.analytics.outstandingAmount(), "outstanding");
            checkEquals(800.0, clinic.analytics.averageFeeBySpecialization().get(Specialization.CARDIOLOGY), "avg cardiology fee");
            checkEquals(1L, clinic.analytics.patientsBySeniorStatus().get(true), "seniors");
            checkEquals(50.0, clinic.analytics.averagePatientAge(), "average age");
            checkEquals("Dr. Heart", clinic.analytics.busiestDoctor().orElseThrow().getKey().getName(), "busiest");
            checkEquals(List.of("Dr. Heart", "Dr. Heart Two"),
                    clinic.analytics.doctorsBySpecialization().get(Specialization.CARDIOLOGY), "grouped names");
            String report = clinic.analytics.buildReport();
            checkContains(report, "CLINIC REPORT");
            checkContains(report, "Revenue collected   : INR 1050.00");
        });
        test("empty clinic report does not fail", () -> {
            String report = new Clinic().analytics.buildReport();
            checkContains(report, "Busiest doctor      : n/a");
            checkContains(report, "(no doctors)");
        });
    }

    private void persistenceTests() {
        group("PersistenceService (CSV I/O + serialization)");
        test("CSV save/load round trip keeps data, links and payment state", () -> {
            Clinic clinic = new Clinic();
            Patient patient = clinic.patientService.registerPatient("Asha O'Brien", 65, nextPhone(), "asha@example.com",
                    List.of("Asthma, mild", "Diabetes"));
            Doctor doctor = clinic.doctor("Dr. Heart", Specialization.CARDIOLOGY, "1000", 10);
            Appointment a1 = clinic.book(patient, doctor, slot(1, 10, 0));
            Appointment a2 = clinic.book(patient, doctor, slot(2, 11, 0));
            clinic.appointmentService.cancelAppointment(a2.getId());
            clinic.appointmentService.completeAppointment(a1.getId());
            Bill bill = clinic.billingService.generateBill(a1.getId());
            clinic.billingService.payBill(bill.getId(), PaymentMethod.CARD);
            Path dir = tempDir();
            clinic.persistence(dir).saveAll();

            Clinic loaded = new Clinic();
            PersistenceService.LoadReport report = loaded.persistence(dir).loadAll();
            checkEquals(List.of(), report.warnings(), "warnings");
            checkEquals("Loaded 1 patient(s), 1 doctor(s), 2 appointment(s), 1 bill(s)", report.summary(), "summary");
            Patient p = loaded.patientService.getPatient(patient.getId());
            checkEquals("Asha O'Brien", p.getName(), "name with apostrophe");
            checkEquals(List.of("Asthma, mild", "Diabetes"), p.getMedicalHistory(), "history with comma");
            Appointment la1 = loaded.appointmentService.getAppointment(a1.getId());
            check(la1.getPatient() == p, "appointment points at the loaded patient instance");
            checkEquals(AppointmentStatus.COMPLETED, la1.getStatus(), "completed status");
            checkEquals(AppointmentStatus.CANCELLED, loaded.appointmentService.getAppointment(a2.getId()).getStatus(), "cancelled");
            Bill lb = loaded.billingService.getBill(bill.getId());
            check(lb.isPaid(), "paid");
            checkEquals(PaymentMethod.CARD, lb.getPaymentMethod(), "method");
            checkAmount("840.00", lb.getTotalAmount(), "total");
            checkEquals("P002", loaded.patient("New Person", 30).getId(), "ID generator synced after load");
        });
        test("bad rows are skipped with warnings, good rows still load", () -> {
            Path dir = tempDir();
            Files.writeString(dir.resolve("patients.csv"), String.join("\n",
                    "id,name,age,phone,email,medicalHistory",
                    "P001,Good Person,30,9000000101,,",
                    "P002,Bad Age,abc,9000000102,,",
                    "P003,Too Few Columns",
                    "P001,Duplicate Id,31,9000000104,,"), StandardCharsets.UTF_8);
            Files.writeString(dir.resolve("appointments.csv"), String.join("\n",
                    "id,patientId,doctorId,dateTime,reason,status",
                    "A001,P999,D001,2030-01-01 10:00,x,CONFIRMED"), StandardCharsets.UTF_8);
            Clinic clinic = new Clinic();
            PersistenceService.LoadReport report = clinic.persistence(dir).loadAll();
            checkEquals(1, report.patients(), "patients loaded");
            String warnings = String.join("\n", report.warnings());
            checkContains(warnings, "patients.csv record 2 skipped: Age must be a whole number");
            checkContains(warnings, "patients.csv record 3 skipped: expected 6 columns");
            checkContains(warnings, "duplicate ID P001");
            checkContains(warnings, "unknown patient P999");
            checkContains(warnings, "doctors.csv not found");
        });
        test("loading from an empty folder reports that nothing was found", () -> {
            Clinic clinic = new Clinic();
            PersistenceService.LoadReport report = clinic.persistence(tempDir().resolve("nothing-here")).loadAll();
            checkEquals(0, report.patients(), "patients");
            checkContains(report.warnings().get(0), "No saved data found");
        });
        test("binary backup/restore preserves shared object references", () -> {
            Clinic clinic = new Clinic();
            Patient patient = clinic.patient("Ann Lee", 30);
            Doctor doctor = clinic.doctor("Dr. Heart", Specialization.CARDIOLOGY, "500", 5);
            Appointment a1 = clinic.book(patient, doctor, slot(1, 10, 0));
            Appointment a2 = clinic.book(patient, doctor, slot(1, 11, 0));
            Path dir = tempDir();
            Path file = clinic.persistence(dir).backup();
            check(Files.size(file) > 0, "backup written");

            Clinic restored = new Clinic();
            PersistenceService.LoadReport report = restored.persistence(dir).restore(file);
            checkEquals(2, report.appointments(), "appointments restored");
            Appointment r1 = restored.appointmentService.getAppointment(a1.getId());
            Appointment r2 = restored.appointmentService.getAppointment(a2.getId());
            check(r1.getPatient() == r2.getPatient(), "both appointments share one Patient object");
            check(r1.getPatient() == restored.patientService.getPatient("P001"), "store holds the same object");
            check(r1.getPatient() != patient, "restored objects are new instances");
        });
        test("deserialization filter rejects classes outside the allow-list", () -> {
            Path file = tempDir().resolve("untrusted.ser");
            SerializationUtil.serialize(new ArrayList<>(List.of(URI.create("http://example.com"))), file);
            checkThrows(InvalidClassException.class, () -> SerializationUtil.deserialize(file, Object.class));
        });
    }

    // ================================================================== end-to-end

    private String runCli(Path dataDir, boolean loadData, boolean seed, String... inputLines) {
        String input = String.join("\n", inputLines) + "\n";
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        PrintStream out = new PrintStream(buffer, true, StandardCharsets.UTF_8);
        Main app = new Main(new ByteArrayInputStream(input.getBytes(StandardCharsets.UTF_8)), out, dataDir);
        app.printBanner();
        if (loadData) {
            app.loadData();
        }
        if (seed) {
            app.seedSampleData();
        }
        app.run();
        return buffer.toString(StandardCharsets.UTF_8);
    }

    private void endToEndTests() {
        group("End-to-end: console UI driven by scripted input");
        test("full workflow: register, book, clash, complete + bill, pay, AI, report, save", () -> {
            endToEndDataDir = tempDir();
            String day = LocalDate.now().plusDays(2).toString();
            String output = runCli(endToEndDataDir, false, false,
                    "2",                                                                  // Doctor management
                    "1", "Dr. Test Heart", "45", "9000000001", "heart@clinic.example", "2", "750", "15",
                    "2",                                                                  // view doctors
                    "0",
                    "1",                                                                  // Patient management
                    "1", "Test Patient", "40", "9000000002", "test.patient@example.com", "Asthma, Dust allergy",
                    "1", "Second Patient", "70", "9000000003", "", "",
                    "3", "patient",                                                       // search
                    "0",
                    "3",                                                                  // Appointment management
                    "1", "P001", "D001", day + " 10:00", "Chest pain",
                    "1", "P002", "D001", day + " 10:00", "Clash attempt",
                    "2",                                                                  // view all
                    "8", "A001", "y",                                                     // complete + bill
                    "0",
                    "4",                                                                  // Billing
                    "2", "B001", "UPI",                                                   // pay
                    "3", "B001",                                                          // summary
                    "6",                                                                  // unpaid bills
                    "0",
                    "5", "chest pain and palpitations", "",                               // AI assistant
                    "6",                                                                  // report
                    "0");                                                                 // save & exit
            checkContains(output, "Doctor registered successfully: D001 - Dr. Test Heart (Cardiology)");
            checkContains(output, "Patient registered successfully: P001 - Test Patient");
            checkContains(output, "Patient registered successfully: P002 - Second Patient");
            checkContains(output, "[Senior]");
            checkContains(output, "Appointment booked successfully: A001 on " + day + " 10:00 with Dr. Test Heart");
            checkContains(output, "[SMS to 9000000002] Dear Test Patient, your appointment A001 with Dr. Test Heart is confirmed");
            checkContains(output, "Error: Dr. Test Heart is already booked at " + day + " 10:00 (appointment A001). Next available slot: "
                    + day + " 10:30.");
            checkContains(output, "Appointment A001 marked as COMPLETED.");
            checkContains(output, "INVOICE B001");
            checkContains(output, "787.50");
            checkContains(output, "Payment of INR 787.50 received for bill B001 via UPI.");
            checkContains(output, "Total   : INR 787.50 [PAID]");
            checkContains(output, "No unpaid bills.");
            checkContains(output, "Suggested specialization(s): Cardiology");
            checkContains(output, "!! URGENT");
            checkContains(output, "1. D001 Dr. Test Heart");
            checkContains(output, "Revenue collected   : INR 787.50");
            checkContains(output, "Data saved to");
            check(!output.contains("Unexpected error"), "no unexpected errors");
            for (String file : List.of("patients.csv", "doctors.csv", "appointments.csv", "bills.csv")) {
                check(Files.exists(endToEndDataDir.resolve(file)), file + " written");
            }
            checkContains(Files.readString(endToEndDataDir.resolve("patients.csv")), "Asthma|Dust allergy");
        });
        test("restart with --loadData restores everything and continues IDs", () -> {
            check(endToEndDataDir != null, "previous end-to-end test must have run");
            String output = runCli(endToEndDataDir, true, false,
                    "1", "2",                                                             // view patients
                    "1", "Third Patient", "30", "9000000004", "", "",                      // new patient -> P003
                    "0",
                    "3", "2", "0",                                                        // view appointments
                    "4", "5", "0",                                                        // view bills
                    "0");
            checkContains(output, "Loaded 2 patient(s), 1 doctor(s), 1 appointment(s), 1 bill(s)");
            checkContains(output, "Asthma, Dust allergy");
            checkContains(output, "Patient registered successfully: P003 - Third Patient");
            checkContains(output, "COMPLETED");
            checkContains(output, "B001  | A001");
            checkContains(output, "PAID");
        });
        test("invalid input never crashes the app; end of input saves and exits", () -> {
            Path dir = tempDir();
            String output = runCli(dir, false, false,
                    "9",                                                                  // invalid main option
                    "1",
                    "1", "R2D2", "30", "9000000009", "", "",                              // invalid name
                    "1", "Valid Name", "abc",                                             // invalid age
                    "1", "Valid Name", "30", "123", "", "",                               // invalid phone
                    "42",                                                                 // invalid sub-menu option
                    "0",
                    "3", "7", "A999",                                                     // unknown appointment
                    "1", "P404",                                                          // unknown patient
                    "0",
                    "4", "2", "B999",                                                     // unknown bill
                    "0");                                                                 // back -> then EOF
            checkContains(output, "Invalid option '9'");
            checkContains(output, "Error: Name 'R2D2' may contain only letters");
            checkContains(output, "Error: Age must be a whole number, got 'abc'");
            checkContains(output, "Error: Phone number '123' must have 10 digits");
            checkContains(output, "Invalid option '42'");
            checkContains(output, "Error: No appointment found with ID 'A999'");
            checkContains(output, "Error: No patient found with ID 'P404'");
            checkContains(output, "Error: No bill found with ID 'B999'");
            checkContains(output, "No more input - saving and exiting.");
            check(!output.contains("Unexpected error"), "no unexpected errors");
        });
        test("sample data: AI booking, reschedule, cancel, backup and restore", () -> {
            Path dir = tempDir();
            String tomorrow = LocalDate.now().plusDays(1).toString();
            String output = runCli(dir, false, true,
                    "5", "fever and cough", "P003", "y",                                  // child -> pediatrics, book
                    "3",
                    "6", "A001", tomorrow + " 15:00",                                     // reschedule
                    "7", "A002",                                                          // cancel
                    "5",                                                                  // upcoming
                    "0",
                    "7", "3", "4", "y", "0",                                              // backup + restore
                    "6",                                                                  // report
                    "0");
            checkContains(output, "Sample data added: 6 doctors, 4 patients, 3 appointments.");
            checkContains(output, "Suggested specialization(s): Pediatrics");
            checkContains(output, "Appointment booked successfully: A004");
            checkContains(output, "Appointment A001 rescheduled to " + tomorrow + " 15:00");
            checkContains(output, "has been moved to " + tomorrow + " 15:00");
            checkContains(output, "Appointment A002 cancelled.");
            checkContains(output, "has been cancelled");
            checkContains(output, "Backup written to");
            checkContains(output, "Restored from backup: 4 patient(s), 6 doctor(s), 4 appointment(s), 0 bill(s)");
            checkContains(output, "CANCELLED=1");
            check(!output.contains("Unexpected error"), "no unexpected errors");
        });
        test("command-line options are parsed", () -> {
            Main.LaunchOptions options = Main.LaunchOptions.parse(new String[]{"--loadData", "--seed", "--dataDir", "custom"});
            check(options.loadData() && options.seed() && !options.help(), "flags");
            checkEquals(Path.of("custom"), options.dataDir(), "data dir");
            checkEquals(Path.of("other"), Main.LaunchOptions.parse(new String[]{"--dataDir=other"}).dataDir(), "inline form");
            checkThrows(IllegalArgumentException.class, () -> Main.LaunchOptions.parse(new String[]{"--bogus"}));
            checkThrows(IllegalArgumentException.class, () -> Main.LaunchOptions.parse(new String[]{"--dataDir"}));
        });
    }
}
