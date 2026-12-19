package com.airtribe.meditrack;

import com.airtribe.meditrack.constants.Constants;
import com.airtribe.meditrack.entity.Appointment;
import com.airtribe.meditrack.entity.AppointmentStatus;
import com.airtribe.meditrack.entity.Bill;
import com.airtribe.meditrack.entity.Doctor;
import com.airtribe.meditrack.entity.Patient;
import com.airtribe.meditrack.entity.PaymentMethod;
import com.airtribe.meditrack.entity.Person;
import com.airtribe.meditrack.entity.Specialization;
import com.airtribe.meditrack.exception.AppointmentNotFoundException;
import com.airtribe.meditrack.exception.InvalidDataException;
import com.airtribe.meditrack.service.AnalyticsService;
import com.airtribe.meditrack.service.AppointmentService;
import com.airtribe.meditrack.service.BillingService;
import com.airtribe.meditrack.service.DoctorService;
import com.airtribe.meditrack.service.NotificationService;
import com.airtribe.meditrack.service.PatientService;
import com.airtribe.meditrack.service.PersistenceService;
import com.airtribe.meditrack.util.AIHelper;
import com.airtribe.meditrack.util.DataStore;
import com.airtribe.meditrack.util.DateUtil;
import com.airtribe.meditrack.util.Validator;

import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Scanner;
import java.util.stream.Collectors;

/**
 * Entry point and menu-driven console interface of MediTrack.
 *
 * <p>{@code Main} is the composition root: it creates the stores and services and wires them
 * together. All business rules live in the services; this class only reads input, calls a
 * service and prints the result. Input and output streams are injected, which lets
 * {@code TestRunner} drive the real menus end-to-end with scripted input.</p>
 *
 * <pre>
 * Usage: java -cp out com.airtribe.meditrack.Main [--loadData] [--seed] [--dataDir &lt;dir&gt;]
 * </pre>
 */
public class Main {

    private static final char BYTE_ORDER_MARK = '﻿';

    private final Scanner scanner;
    private final PrintStream out;
    private final PatientService patientService;
    private final DoctorService doctorService;
    private final AppointmentService appointmentService;
    private final BillingService billingService;
    private final AnalyticsService analyticsService;
    private final PersistenceService persistenceService;
    private final NotificationService notificationService;
    private boolean running;
    private boolean bannerShown;

    /**
     * Builds the application.
     *
     * @param in      where commands are read from
     * @param out     where output is written
     * @param dataDir folder for CSV files and backups
     */
    public Main(InputStream in, PrintStream out, Path dataDir) {
        this.scanner = new Scanner(in, StandardCharsets.UTF_8);
        this.out = out;
        DataStore<Patient> patients = new DataStore<>("Patient");
        DataStore<Doctor> doctors = new DataStore<>("Doctor");
        DataStore<Appointment> appointments = new DataStore<>("Appointment");
        DataStore<Bill> bills = new DataStore<>("Bill");
        this.patientService = new PatientService(patients);
        this.doctorService = new DoctorService(doctors);
        this.appointmentService = new AppointmentService(appointments, patientService, doctorService);
        this.billingService = new BillingService(bills, appointmentService);
        this.analyticsService = new AnalyticsService(patientService, doctorService, appointmentService, billingService);
        this.persistenceService = new PersistenceService(dataDir, patients, doctors, appointments, bills);
        this.notificationService = new NotificationService(out);
        this.appointmentService.addObserver(notificationService);
    }

    /**
     * Launches the console application.
     *
     * @param args {@code --loadData} loads saved CSV data, {@code --seed} adds sample data to an
     *             empty clinic, {@code --dataDir <dir>} chooses the data folder, {@code --help}
     */
    public static void main(String[] args) {
        LaunchOptions options;
        try {
            options = LaunchOptions.parse(args);
        } catch (IllegalArgumentException e) {
            System.err.println("Error: " + e.getMessage());
            printUsage(System.err);
            System.exit(2);
            return;
        }
        if (options.help()) {
            printUsage(System.out);
            return;
        }
        Main app = new Main(System.in, System.out, options.dataDir());
        app.printBanner();
        if (options.loadData()) {
            app.loadData();
        }
        if (options.seed()) {
            app.seedSampleData();
        }
        app.run();
    }

    /**
     * Parsed command-line options.
     *
     * @param loadData load saved CSV data at start-up
     * @param seed     add sample data when the clinic is empty
     * @param help     print usage and exit
     * @param dataDir  data folder
     */
    public record LaunchOptions(boolean loadData, boolean seed, boolean help, Path dataDir) {

        /**
         * Parses command-line arguments.
         *
         * @param args the arguments
         * @return the options
         * @throws IllegalArgumentException for unknown options or a missing value
         */
        public static LaunchOptions parse(String[] args) {
            boolean load = false;
            boolean seed = false;
            boolean help = false;
            Path dir = Paths.get(Constants.DATA_DIR);
            for (int i = 0; i < args.length; i++) {
                String arg = args[i];
                switch (arg) {
                    case "--loadData", "--load-data" -> load = true;
                    case "--seed", "--demo" -> seed = true;
                    case "--help", "-h" -> help = true;
                    case "--dataDir", "--data-dir" -> {
                        if (i + 1 >= args.length) {
                            throw new IllegalArgumentException(arg + " needs a directory");
                        }
                        dir = Paths.get(args[++i]);
                    }
                    default -> {
                        if (arg.startsWith("--dataDir=")) {
                            dir = Paths.get(arg.substring("--dataDir=".length()));
                        } else {
                            throw new IllegalArgumentException("Unknown option: " + arg);
                        }
                    }
                }
            }
            return new LaunchOptions(load, seed, help, dir);
        }
    }

    private static void printUsage(PrintStream stream) {
        stream.println("Usage: java -cp out com.airtribe.meditrack.Main [options]");
        stream.println("  --loadData        load previously saved CSV data at start-up");
        stream.println("  --seed            add sample doctors, patients and appointments if the clinic is empty");
        stream.println("  --dataDir <dir>   folder for CSV files and backups (default: " + Constants.DATA_DIR + ")");
        stream.println("  --help            show this help");
    }

    // ================================================================== main loop

    /** Runs the menu loop until the user exits or input ends. Data is saved on exit. */
    public void run() {
        running = true;
        if (!bannerShown) {
            printBanner();
        }
        try {
            while (running) {
                out.println();
                out.println("================ MAIN MENU ================");
                out.println(" 1. Patient management");
                out.println(" 2. Doctor management");
                out.println(" 3. Appointment management");
                out.println(" 4. Billing");
                out.println(" 5. AI assistant (symptom checker)");
                out.println(" 6. Reports & analytics");
                out.println(" 7. Data management (save / load / backup)");
                out.println(" 0. Save & exit");
                String choice = prompt("Select an option: ");
                switch (choice) {
                    case "1" -> patientMenu();
                    case "2" -> doctorMenu();
                    case "3" -> appointmentMenu();
                    case "4" -> billingMenu();
                    case "5" -> execute(this::aiAssistant);
                    case "6" -> execute(this::showReport);
                    case "7" -> dataMenu();
                    case "0" -> exitApplication();
                    default -> out.println("Invalid option '" + choice + "'. Please choose a number from the menu.");
                }
            }
        } catch (EndOfInputException e) {
            out.println();
            out.println("No more input - saving and exiting.");
            exitApplication();
        }
    }

    /** Prints the application banner (once; {@link #run()} skips it if already shown). */
    public void printBanner() {
        bannerShown = true;
        String rule = "=".repeat(60);
        out.println(rule);
        out.println("  " + Constants.APP_NAME + " v" + Constants.APP_VERSION + " - Clinic & Appointment Management");
        out.println("  Data folder: " + persistenceService.getDataDir().toAbsolutePath().normalize());
        out.println("  Clinic hours " + Constants.CLINIC_OPENING_TIME + "-" + Constants.CLINIC_CLOSING_TIME
                + ", " + Constants.SLOT_DURATION_MINUTES + "-minute slots");
        out.println(rule);
    }

    private void exitApplication() {
        running = false;
        try {
            persistenceService.saveAll();
            out.println("Data saved to " + persistenceService.getDataDir().toAbsolutePath().normalize());
        } catch (IOException e) {
            out.println("Warning: could not save data: " + e.getMessage());
        }
        out.println("Thank you for using " + Constants.APP_NAME + ". Goodbye!");
    }

    // ================================================================== start-up helpers

    /** Loads saved CSV data and prints what was loaded. */
    public void loadData() {
        try {
            PersistenceService.LoadReport report = persistenceService.loadAll();
            out.println(report.summary() + " from " + persistenceService.getDataDir());
            report.warnings().forEach(w -> out.println("  warning: " + w));
        } catch (IOException e) {
            out.println("Could not load data: " + e.getMessage());
        }
    }

    /** Adds sample doctors, patients and appointments (dated from tomorrow) to an empty clinic. */
    public void seedSampleData() {
        if (patientService.count() > 0 || doctorService.count() > 0) {
            out.println("Sample data skipped: the clinic already has data.");
            return;
        }
        Doctor rao = doctorService.registerDoctor("Dr. Asha Rao", 45, "9876500001", "asha.rao@clinic.example",
                Specialization.CARDIOLOGY, new BigDecimal("800"), 18);
        Doctor mehta = doctorService.registerDoctor("Dr. Vikram Mehta", 38, "9876500002", "vikram.mehta@clinic.example",
                Specialization.GENERAL_MEDICINE, new BigDecimal("400"), 10);
        doctorService.registerDoctor("Dr. Neha Kapoor", 35, "9876500003", "neha.kapoor@clinic.example",
                Specialization.DERMATOLOGY, new BigDecimal("600"), 8);
        doctorService.registerDoctor("Dr. Arjun Iyer", 50, "9876500004", "arjun.iyer@clinic.example",
                Specialization.ORTHOPEDICS, new BigDecimal("700"), 22);
        Doctor nair = doctorService.registerDoctor("Dr. Priya Nair", 42, "9876500005", "priya.nair@clinic.example",
                Specialization.PEDIATRICS, new BigDecimal("500"), 15);
        doctorService.registerDoctor("Dr. Sameer Khan", 47, "9876500006", "sameer.khan@clinic.example",
                Specialization.NEUROLOGY, new BigDecimal("900"), 20);

        Patient rahul = patientService.registerPatient("Rahul Sharma", 34, "9123400001", "rahul.sharma@example.com", List.of("Asthma"));
        Patient meera = patientService.registerPatient("Meera Joshi", 67, "9123400002", "meera.joshi@example.com",
                List.of("Hypertension", "Type 2 diabetes"));
        Patient karan = patientService.registerPatient("Karan Patel", 8, "9123400003", "", List.of());
        patientService.registerPatient("Ananya Gupta", 29, "9123400004", "ananya.gupta@example.com", List.of("Penicillin allergy"));

        LocalDate tomorrow = LocalDate.now().plusDays(1);
        notificationService.setConsoleOutputEnabled(false);
        try {
            appointmentService.bookAppointment(rahul.getId(), mehta.getId(), tomorrow.atTime(10, 0), "Persistent cough and mild fever");
            appointmentService.bookAppointment(meera.getId(), rao.getId(), tomorrow.atTime(11, 30), "Blood pressure review");
            appointmentService.bookAppointment(karan.getId(), nair.getId(), tomorrow.plusDays(1).atTime(9, 30), "Vaccination");
        } finally {
            notificationService.setConsoleOutputEnabled(true);
        }
        out.println("Sample data added: " + doctorService.count() + " doctors, " + patientService.count()
                + " patients, " + appointmentService.count() + " appointments.");
    }

    // ================================================================== sub-menus

    private void patientMenu() {
        showSubMenu("Patient Management", List.of(
                new MenuItem("1", "Register new patient", this::addPatient),
                new MenuItem("2", "View all patients", this::listPatients),
                new MenuItem("3", "Search patients (name / ID / phone / email)", this::searchPatients),
                new MenuItem("4", "Search patients by age range", this::searchPatientsByAge),
                new MenuItem("5", "Update patient contact details", this::updatePatientContact),
                new MenuItem("6", "Add medical history entry", this::addMedicalHistory),
                new MenuItem("7", "Delete patient", this::deletePatient)));
    }

    private void doctorMenu() {
        showSubMenu("Doctor Management", List.of(
                new MenuItem("1", "Register new doctor", this::addDoctor),
                new MenuItem("2", "View all doctors", this::listDoctors),
                new MenuItem("3", "Search doctors (name / ID / specialization)", this::searchDoctors),
                new MenuItem("4", "Filter doctors by specialization", this::filterDoctorsBySpecialization),
                new MenuItem("5", "View doctors sorted by fee", this::listDoctorsByFee),
                new MenuItem("6", "Update consultation fee", this::updateDoctorFee),
                new MenuItem("7", "Delete doctor", this::deleteDoctor)));
    }

    private void appointmentMenu() {
        showSubMenu("Appointment Management", List.of(
                new MenuItem("1", "Book appointment", this::bookAppointment),
                new MenuItem("2", "View all appointments", this::listAppointments),
                new MenuItem("3", "View appointments of a patient", this::listAppointmentsForPatient),
                new MenuItem("4", "View appointments of a doctor", this::listAppointmentsForDoctor),
                new MenuItem("5", "View upcoming appointments", this::listUpcomingAppointments),
                new MenuItem("6", "Reschedule appointment", this::rescheduleAppointment),
                new MenuItem("7", "Cancel appointment", this::cancelAppointment),
                new MenuItem("8", "Complete appointment (and bill)", this::completeAppointment)));
    }

    private void billingMenu() {
        showSubMenu("Billing", List.of(
                new MenuItem("1", "Generate bill for a completed appointment", this::generateBill),
                new MenuItem("2", "Pay bill", this::payBill),
                new MenuItem("3", "View bill summary", this::viewBillSummary),
                new MenuItem("4", "View invoice", this::viewInvoice),
                new MenuItem("5", "View all bills", this::listBills),
                new MenuItem("6", "View unpaid bills", this::listUnpaidBills)));
    }

    private void dataMenu() {
        showSubMenu("Data Management", List.of(
                new MenuItem("1", "Save all data to CSV", this::saveData),
                new MenuItem("2", "Reload data from CSV (discards unsaved changes)", this::reloadData),
                new MenuItem("3", "Create binary backup (serialization)", this::backupData),
                new MenuItem("4", "Restore from binary backup", this::restoreData)));
    }

    // ================================================================== patient actions

    private void addPatient() {
        String name = prompt("Full name: ");
        int age = Validator.parseInt(prompt("Age: "), "Age");
        String phone = prompt("Phone (10 digits, optional +country code): ");
        String email = prompt("Email (optional): ");
        List<String> history = splitList(prompt("Medical history, comma-separated (optional): "));
        Patient patient = patientService.registerPatient(name, age, phone, email, history);
        out.println("Patient registered successfully: " + patient.getId() + " - " + patient.getName());
    }

    private void listPatients() {
        printPeople(patientService.getAllPatients(), "Medical history", "No patients registered yet.");
    }

    private void searchPatients() {
        String keyword = prompt("Search text: ");
        printPeople(patientService.search(keyword), "Medical history", "No patients match '" + keyword + "'.");
    }

    private void searchPatientsByAge() {
        int min = Validator.parseInt(prompt("Minimum age: "), "Minimum age");
        int max = Validator.parseInt(prompt("Maximum age: "), "Maximum age");
        List<Patient> result = (min == max) ? patientService.search(min) : patientService.search(min, max);
        printPeople(result, "Medical history", "No patients aged " + min + "-" + max + ".");
    }

    private void updatePatientContact() {
        Patient patient = patientService.getPatient(prompt("Patient ID: "));
        out.println("Current: " + patient.toDisplayString());
        String phone = promptOptional("New phone (blank keeps " + patient.getPhone() + "): ");
        String email = promptOptional("New email (blank keeps current): ");
        patientService.updateContact(patient.getId(), phone, email);
        out.println("Patient " + patient.getId() + " updated.");
    }

    private void addMedicalHistory() {
        String id = prompt("Patient ID: ");
        String entry = prompt("Condition to add: ");
        Patient patient = patientService.addMedicalHistory(id, entry);
        out.println("Medical history of " + patient.getName() + ": " + String.join(", ", patient.getMedicalHistory()));
    }

    private void deletePatient() {
        Patient patient = patientService.getPatient(prompt("Patient ID: "));
        appointmentService.ensureCanBeDeleted(patient.getId());
        if (confirm("Delete patient " + patient.getName() + " (" + patient.getId() + ")? (y/n): ")) {
            patientService.removePatient(patient.getId());
            out.println("Patient " + patient.getId() + " deleted.");
        } else {
            out.println("Deletion cancelled.");
        }
    }

    // ================================================================== doctor actions

    private void addDoctor() {
        String name = prompt("Full name (e.g. Dr. Jane Doe): ");
        int age = Validator.parseInt(prompt("Age: "), "Age");
        String phone = prompt("Phone (10 digits, optional +country code): ");
        String email = prompt("Email (optional): ");
        Specialization specialization = promptSpecialization();
        BigDecimal fee = Validator.parseAmount(prompt("Consultation fee (" + Constants.CURRENCY + "): "), "Consultation fee");
        int experience = Validator.parseInt(prompt("Years of experience: "), "Years of experience");
        Doctor doctor = doctorService.registerDoctor(name, age, phone, email, specialization, fee, experience);
        out.println("Doctor registered successfully: " + doctor.getId() + " - " + doctor.getName()
                + " (" + doctor.getSpecialization().getDisplayName() + ")");
    }

    private void listDoctors() {
        printPeople(doctorService.getAllDoctors(), "Specialization | Fee | Experience", "No doctors registered yet.");
    }

    private void listDoctorsByFee() {
        printPeople(doctorService.getDoctorsSortedByFee(), "Specialization | Fee | Experience", "No doctors registered yet.");
    }

    private void searchDoctors() {
        String keyword = prompt("Search text: ");
        printPeople(doctorService.search(keyword), "Specialization | Fee | Experience", "No doctors match '" + keyword + "'.");
    }

    private void filterDoctorsBySpecialization() {
        Specialization specialization = promptSpecialization();
        printPeople(doctorService.search(specialization), "Specialization | Fee | Experience",
                "No " + specialization.getDisplayName() + " doctors registered.");
    }

    private void updateDoctorFee() {
        Doctor doctor = doctorService.getDoctor(prompt("Doctor ID: "));
        BigDecimal fee = Validator.parseAmount(prompt("New fee (current " + doctor.getConsultationFee().toPlainString() + "): "),
                "Consultation fee");
        doctorService.updateConsultationFee(doctor.getId(), fee);
        out.println("Fee of " + doctor.getName() + " is now " + Constants.CURRENCY + " " + doctor.getConsultationFee().toPlainString());
    }

    private void deleteDoctor() {
        Doctor doctor = doctorService.getDoctor(prompt("Doctor ID: "));
        appointmentService.ensureCanBeDeleted(doctor.getId());
        if (confirm("Delete doctor " + doctor.getName() + " (" + doctor.getId() + ")? (y/n): ")) {
            doctorService.removeDoctor(doctor.getId());
            out.println("Doctor " + doctor.getId() + " deleted.");
        } else {
            out.println("Deletion cancelled.");
        }
    }

    // ================================================================== appointment actions

    private void bookAppointment() {
        Patient patient = patientService.getPatient(prompt("Patient ID: "));
        Doctor doctor = doctorService.getDoctor(prompt("Doctor ID: "));
        Optional<LocalDateTime> nextFree = appointmentService.findNextAvailableSlot(doctor.getId(), LocalDateTime.now());
        nextFree.ifPresent(slot -> out.println("Next available slot for " + doctor.getName() + ": " + DateUtil.format(slot)));
        String when = prompt("Date & time (" + Constants.DATE_TIME_HINT + ", blank = next available): ");
        LocalDateTime dateTime = when.isBlank()
                ? nextFree.orElseThrow(() -> new InvalidDataException("No free slot in the next " + Constants.SLOT_SEARCH_DAYS + " days"))
                : DateUtil.parseDateTime(when);
        String reason = prompt("Reason for visit (optional): ");
        Appointment appointment = appointmentService.bookAppointment(patient.getId(), doctor.getId(), dateTime, reason);
        out.println("Appointment booked successfully: " + appointment.getId() + " on "
                + DateUtil.format(appointment.getDateTime()) + " with " + doctor.getName());
    }

    private void listAppointments() {
        printAppointments(appointmentService.getAllAppointments(), "No appointments yet.");
    }

    private void listAppointmentsForPatient() {
        Patient patient = patientService.getPatient(prompt("Patient ID: "));
        printAppointments(appointmentService.getAppointmentsForPatient(patient.getId()),
                patient.getName() + " has no appointments.");
    }

    private void listAppointmentsForDoctor() {
        Doctor doctor = doctorService.getDoctor(prompt("Doctor ID: "));
        printAppointments(appointmentService.getAppointmentsForDoctor(doctor.getId()),
                doctor.getName() + " has no appointments.");
    }

    private void listUpcomingAppointments() {
        printAppointments(appointmentService.getUpcomingAppointments(), "No upcoming appointments.");
    }

    private void rescheduleAppointment() throws AppointmentNotFoundException {
        Appointment appointment = appointmentService.getAppointment(prompt("Appointment ID: "));
        out.println("Current: " + appointment.toDisplayString());
        LocalDateTime dateTime = DateUtil.parseDateTime(prompt("New date & time (" + Constants.DATE_TIME_HINT + "): "));
        appointmentService.rescheduleAppointment(appointment.getId(), dateTime);
        out.println("Appointment " + appointment.getId() + " rescheduled to " + DateUtil.format(dateTime));
    }

    private void cancelAppointment() throws AppointmentNotFoundException {
        Appointment appointment = appointmentService.cancelAppointment(prompt("Appointment ID: "));
        out.println("Appointment " + appointment.getId() + " cancelled.");
    }

    private void completeAppointment() throws AppointmentNotFoundException {
        Appointment appointment = appointmentService.completeAppointment(prompt("Appointment ID: "));
        out.println("Appointment " + appointment.getId() + " marked as " + AppointmentStatus.COMPLETED + ".");
        if (confirm("Generate the bill now? (y/n): ")) {
            Bill bill = billingService.generateBill(appointment.getId());
            out.println(bill.toInvoiceString());
        }
    }

    // ================================================================== billing actions

    private void generateBill() throws AppointmentNotFoundException {
        Bill bill = billingService.generateBill(prompt("Appointment ID: "));
        out.println(bill.toInvoiceString());
    }

    private void payBill() {
        Bill bill = billingService.getBill(prompt("Bill ID: "));
        out.println("Amount due: " + Constants.CURRENCY + " " + bill.getAmountDue().toPlainString());
        PaymentMethod method = PaymentMethod.fromString(prompt("Payment method (" + PaymentMethod.options() + "): "));
        billingService.payBill(bill.getId(), method);
        out.println("Payment of " + Constants.CURRENCY + " " + bill.getTotalAmount().toPlainString()
                + " received for bill " + bill.getId() + " via " + method + ".");
    }

    private void viewBillSummary() {
        out.println(billingService.getBillSummary(prompt("Bill ID: ")).toDisplayString());
    }

    private void viewInvoice() {
        out.println(billingService.getBill(prompt("Bill ID: ")).toInvoiceString());
    }

    private void listBills() {
        printBills(billingService.getAllBills(), "No bills yet.");
    }

    private void listUnpaidBills() {
        printBills(billingService.getUnpaidBills(), "No unpaid bills.");
    }

    // ================================================================== AI assistant & reports

    private void aiAssistant() {
        out.println("Rule-based assistant - suggestions only, not a medical diagnosis.");
        String symptoms = prompt("Describe the symptoms: ");
        String patientId = prompt("Patient ID (optional, enables booking): ");
        Patient patient = patientId.isBlank() ? null : patientService.getPatient(patientId);
        AIHelper.SymptomAnalysis analysis = patient == null
                ? AIHelper.analyzeSymptoms(symptoms)
                : AIHelper.analyzeSymptoms(symptoms, patient.getAge());

        out.println("Suggested specialization(s): " + analysis.recommendedSpecializations().stream()
                .map(Specialization::getDisplayName).collect(Collectors.joining(", ")));
        if (analysis.urgent()) {
            out.println("!! URGENT: these symptoms may need emergency care.");
        }
        out.println("Advice: " + analysis.advice());

        List<Doctor> doctors = AIHelper.recommendDoctors(analysis, doctorService.getAllDoctors());
        if (doctors.isEmpty()) {
            out.println("No suitable doctors are registered yet.");
            return;
        }
        out.println("Recommended doctors:");
        LocalDateTime now = LocalDateTime.now();
        for (int i = 0; i < doctors.size(); i++) {
            Doctor doctor = doctors.get(i);
            String slot = appointmentService.findNextAvailableSlot(doctor.getId(), now)
                    .map(DateUtil::format).orElse("no free slot in " + Constants.SLOT_SEARCH_DAYS + " days");
            out.printf("  %d. %s %s (%s, %d yrs exp, fee %s %s) - next free slot: %s%n", i + 1, doctor.getId(),
                    doctor.getName(), doctor.getSpecialization().getDisplayName(), doctor.getYearsOfExperience(),
                    Constants.CURRENCY, doctor.getConsultationFee().toPlainString(), slot);
        }
        if (patient != null) {
            Doctor best = doctors.get(0);
            Optional<LocalDateTime> slot = appointmentService.findNextAvailableSlot(best.getId(), now);
            if (slot.isPresent() && confirm("Book " + best.getName() + " at " + DateUtil.format(slot.get())
                    + " for " + patient.getName() + "? (y/n): ")) {
                Appointment appointment = appointmentService.bookAppointment(patient.getId(), best.getId(), slot.get(), symptoms);
                out.println("Appointment booked successfully: " + appointment.getId() + " on "
                        + DateUtil.format(appointment.getDateTime()) + " with " + best.getName());
            }
        }
    }

    private void showReport() {
        out.println(analyticsService.buildReport());
    }

    // ================================================================== data actions

    private void saveData() throws IOException {
        persistenceService.saveAll();
        out.println("Data saved to " + persistenceService.getDataDir().toAbsolutePath().normalize());
    }

    private void reloadData() {
        if (confirm("Reload from CSV and discard unsaved changes? (y/n): ")) {
            loadData();
        } else {
            out.println("Reload cancelled.");
        }
    }

    private void backupData() throws IOException {
        Path file = persistenceService.backup();
        out.println("Backup written to " + file.toAbsolutePath().normalize());
    }

    private void restoreData() throws IOException, ClassNotFoundException {
        if (!confirm("Restore the backup and discard current data? (y/n): ")) {
            out.println("Restore cancelled.");
            return;
        }
        Path file = persistenceService.getDataDir().resolve(Constants.BACKUP_FILE);
        PersistenceService.LoadReport report = persistenceService.restore(file);
        out.println("Restored from backup: " + report.summary().replace("Loaded ", ""));
    }

    // ================================================================== printing

    private void printPeople(List<? extends Person> people, String detailsHeader, String emptyMessage) {
        if (people.isEmpty()) {
            out.println(emptyMessage);
            return;
        }
        out.printf("%-5s | %-24s | %3s | %-14s | %s%n", "ID", "Name", "Age", "Phone", detailsHeader);
        out.println("-".repeat(100));
        people.forEach(person -> out.println(person.toDisplayString())); // polymorphic call
        out.println(people.size() + " record(s)");
    }

    private void printAppointments(List<Appointment> appointments, String emptyMessage) {
        if (appointments.isEmpty()) {
            out.println(emptyMessage);
            return;
        }
        out.printf("%-5s | %-16s | %-26s | %-28s | %-9s | %s%n", "ID", "Date & time", "Patient", "Doctor", "Status", "Reason");
        out.println("-".repeat(110));
        appointments.forEach(a -> out.println(a.toDisplayString()));
        out.println(appointments.size() + " appointment(s)");
    }

    private void printBills(List<Bill> bills, String emptyMessage) {
        if (bills.isEmpty()) {
            out.println(emptyMessage);
            return;
        }
        out.printf("%-5s | %-5s | %-20s | %-22s | %-13s | %s%n", "Bill", "Appt", "Patient", "Doctor", "Total", "Status");
        out.println("-".repeat(90));
        bills.forEach(b -> out.println(b.toDisplayString()));
        out.println(bills.size() + " bill(s)");
    }

    // ================================================================== input helpers

    @FunctionalInterface
    private interface Action {
        void run() throws Exception;
    }

    private record MenuItem(String key, String label, Action action) {
    }

    /** Signals that the input stream ended (Ctrl+D / end of a piped script). */
    private static final class EndOfInputException extends RuntimeException {
        private static final long serialVersionUID = 1L;
    }

    private void showSubMenu(String title, List<MenuItem> items) {
        while (running) {
            out.println();
            out.println("---- " + title + " ----");
            items.forEach(item -> out.printf(" %s. %s%n", item.key(), item.label()));
            out.println(" 0. Back to main menu");
            String choice = prompt("Select an option: ");
            if (choice.equals("0")) {
                return;
            }
            Optional<MenuItem> selected = items.stream().filter(item -> item.key().equals(choice)).findFirst();
            if (selected.isPresent()) {
                execute(selected.get().action());
            } else {
                out.println("Invalid option '" + choice + "'. Please choose a number from the menu.");
            }
        }
    }

    /**
     * Runs one action and turns expected failures into friendly messages, so a mistake never
     * crashes the application. End of input is passed on so the main loop can exit cleanly.
     */
    private void execute(Action action) {
        try {
            action.run();
        } catch (EndOfInputException e) {
            throw e;
        } catch (InvalidDataException | AppointmentNotFoundException e) {
            out.println("Error: " + e.getMessage());
        } catch (IOException e) {
            out.println("File error: " + e.getMessage());
        } catch (Exception e) {
            out.println("Unexpected error: " + e);
        }
    }

    private String prompt(String label) {
        out.print(label);
        out.flush();
        if (!scanner.hasNextLine()) {
            throw new EndOfInputException();
        }
        String line = scanner.nextLine();
        // Some shells (e.g. Windows PowerShell) prefix piped input with a UTF-8 byte-order mark.
        if (!line.isEmpty() && line.charAt(0) == BYTE_ORDER_MARK) {
            line = line.substring(1);
        }
        return line.trim();
    }

    private String promptOptional(String label) {
        String value = prompt(label);
        return value.isEmpty() ? null : value;
    }

    private boolean confirm(String label) {
        String answer = prompt(label);
        return answer.equalsIgnoreCase("y") || answer.equalsIgnoreCase("yes");
    }

    private Specialization promptSpecialization() {
        Specialization[] values = Specialization.values();
        String options = Arrays.stream(values)
                .map(s -> (s.ordinal() + 1) + "=" + s.getDisplayName())
                .collect(Collectors.joining(", "));
        out.println("Specializations: " + options);
        return Specialization.fromString(prompt("Specialization (number or name): "));
    }

    private static List<String> splitList(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        return Arrays.stream(text.split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList();
    }
}
