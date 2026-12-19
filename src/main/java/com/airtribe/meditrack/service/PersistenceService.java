package com.airtribe.meditrack.service;

import com.airtribe.meditrack.constants.Constants;
import com.airtribe.meditrack.entity.Appointment;
import com.airtribe.meditrack.entity.AppointmentStatus;
import com.airtribe.meditrack.entity.Bill;
import com.airtribe.meditrack.entity.Doctor;
import com.airtribe.meditrack.entity.Patient;
import com.airtribe.meditrack.entity.PaymentMethod;
import com.airtribe.meditrack.entity.Specialization;
import com.airtribe.meditrack.exception.InvalidDataException;
import com.airtribe.meditrack.interfaces.Identifiable;
import com.airtribe.meditrack.util.CSVUtil;
import com.airtribe.meditrack.util.DataStore;
import com.airtribe.meditrack.util.DateUtil;
import com.airtribe.meditrack.util.IdGenerator;
import com.airtribe.meditrack.util.SerializationUtil;
import com.airtribe.meditrack.util.Validator;

import java.io.IOException;
import java.io.Serializable;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * Saves and loads the whole clinic.
 *
 * <ul>
 *   <li><b>CSV</b> ({@link #saveAll()} / {@link #loadAll()}): human-readable files, one per
 *       entity. Appointments and bills refer to people by ID and are re-linked on load. A bad
 *       row is skipped with a warning instead of aborting the whole load.</li>
 *   <li><b>Serialization</b> ({@link #backup()} / {@link #restore(Path)}): a single binary
 *       snapshot of the object graph; shared references (the same patient in several
 *       appointments) are preserved automatically.</li>
 * </ul>
 * After loading, the {@link IdGenerator} is moved past the highest loaded ID so new IDs never clash.
 */
public class PersistenceService {

    private static final String[] PATIENT_HEADER = {"id", "name", "age", "phone", "email", "medicalHistory"};
    private static final String[] DOCTOR_HEADER =
            {"id", "name", "age", "phone", "email", "specialization", "consultationFee", "yearsOfExperience"};
    private static final String[] APPOINTMENT_HEADER = {"id", "patientId", "doctorId", "dateTime", "reason", "status"};
    private static final String[] BILL_HEADER = {"id", "appointmentId", "patientId", "patientName", "doctorId",
            "doctorName", "consultationFee", "discount", "tax", "totalAmount", "pricingPolicy", "generatedAt",
            "paid", "paymentMethod", "paidAt"};
    private static final String[] DATA_FILES =
            {Constants.PATIENTS_FILE, Constants.DOCTORS_FILE, Constants.APPOINTMENTS_FILE, Constants.BILLS_FILE};

    private final Path dataDir;
    private final DataStore<Patient> patients;
    private final DataStore<Doctor> doctors;
    private final DataStore<Appointment> appointments;
    private final DataStore<Bill> bills;
    private final IdGenerator idGenerator;

    /**
     * Summary of a load or restore.
     *
     * @param patients     patients loaded
     * @param doctors      doctors loaded
     * @param appointments appointments loaded
     * @param bills        bills loaded
     * @param warnings     skipped rows and other problems
     */
    public record LoadReport(int patients, int doctors, int appointments, int bills, List<String> warnings) {

        /** @return a one-line summary */
        public String summary() {
            return String.format("Loaded %d patient(s), %d doctor(s), %d appointment(s), %d bill(s)",
                    patients, doctors, appointments, bills);
        }
    }

    /**
     * Serializable snapshot of the whole clinic, written by {@link #backup(Path)}.
     *
     * @param patients     all patients
     * @param doctors      all doctors
     * @param appointments all appointments
     * @param bills        all bills
     */
    public record ClinicSnapshot(@SuppressWarnings("serial") List<Patient> patients,
                                 @SuppressWarnings("serial") List<Doctor> doctors,
                                 @SuppressWarnings("serial") List<Appointment> appointments,
                                 @SuppressWarnings("serial") List<Bill> bills) implements Serializable {
        private static final long serialVersionUID = 1L;
    }

    /**
     * Creates the service.
     *
     * @param dataDir      folder holding the CSV files and backups
     * @param patients     patient store
     * @param doctors      doctor store
     * @param appointments appointment store
     * @param bills        bill store
     */
    public PersistenceService(Path dataDir, DataStore<Patient> patients, DataStore<Doctor> doctors,
                              DataStore<Appointment> appointments, DataStore<Bill> bills) {
        this.dataDir = Validator.requireNonNull(dataDir, "Data directory");
        this.patients = Validator.requireNonNull(patients, "Patient store");
        this.doctors = Validator.requireNonNull(doctors, "Doctor store");
        this.appointments = Validator.requireNonNull(appointments, "Appointment store");
        this.bills = Validator.requireNonNull(bills, "Bill store");
        this.idGenerator = IdGenerator.getInstance();
    }

    /** @return the data folder */
    public Path getDataDir() {
        return dataDir;
    }

    // ------------------------------------------------------------------ CSV

    /**
     * Writes every store to its CSV file.
     *
     * @throws IOException if a file cannot be written
     */
    public synchronized void saveAll() throws IOException {
        CSVUtil.write(dataDir.resolve(Constants.PATIENTS_FILE), PATIENT_HEADER,
                patients.findAll().stream().map(PersistenceService::patientToRow).toList());
        CSVUtil.write(dataDir.resolve(Constants.DOCTORS_FILE), DOCTOR_HEADER,
                doctors.findAll().stream().map(PersistenceService::doctorToRow).toList());
        CSVUtil.write(dataDir.resolve(Constants.APPOINTMENTS_FILE), APPOINTMENT_HEADER,
                appointments.findAll().stream().map(PersistenceService::appointmentToRow).toList());
        CSVUtil.write(dataDir.resolve(Constants.BILLS_FILE), BILL_HEADER,
                bills.findAll().stream().map(PersistenceService::billToRow).toList());
    }

    /**
     * Replaces the in-memory data with the contents of the CSV files. The files are read and
     * parsed completely before the stores are touched, so an I/O error leaves the current
     * data intact.
     *
     * @return what was loaded and what was skipped
     * @throws IOException if a file exists but cannot be read
     */
    public synchronized LoadReport loadAll() throws IOException {
        List<String> warnings = new ArrayList<>();
        boolean anyFile = Arrays.stream(DATA_FILES).anyMatch(f -> Files.exists(dataDir.resolve(f)));
        if (!anyFile) {
            warnings.add("No saved data found in '" + dataDir + "'");
            return new LoadReport(0, 0, 0, 0, warnings);
        }

        Map<String, Patient> patientsById =
                indexById(readRows(Constants.PATIENTS_FILE, PersistenceService::rowToPatient, warnings), Constants.PATIENTS_FILE, warnings);
        Map<String, Doctor> doctorsById =
                indexById(readRows(Constants.DOCTORS_FILE, PersistenceService::rowToDoctor, warnings), Constants.DOCTORS_FILE, warnings);
        Map<String, Appointment> appointmentsById = indexById(readRows(Constants.APPOINTMENTS_FILE,
                row -> rowToAppointment(row, patientsById, doctorsById), warnings), Constants.APPOINTMENTS_FILE, warnings);
        Map<String, Bill> billsById = indexById(readRows(Constants.BILLS_FILE,
                row -> rowToBill(row, appointmentsById), warnings), Constants.BILLS_FILE, warnings);

        replaceAll(new ArrayList<>(patientsById.values()), new ArrayList<>(doctorsById.values()),
                new ArrayList<>(appointmentsById.values()), new ArrayList<>(billsById.values()));
        return new LoadReport(patientsById.size(), doctorsById.size(), appointmentsById.size(), billsById.size(), warnings);
    }

    // ------------------------------------------------------------------ serialization

    /**
     * Writes a binary snapshot to {@code <dataDir>/meditrack-backup.ser}.
     *
     * @return the backup file
     * @throws IOException if writing fails
     */
    public Path backup() throws IOException {
        Path file = dataDir.resolve(Constants.BACKUP_FILE);
        backup(file);
        return file;
    }

    /**
     * Writes a binary snapshot to the given file.
     *
     * @param file the backup file
     * @throws IOException if writing fails
     */
    public synchronized void backup(Path file) throws IOException {
        ClinicSnapshot snapshot = new ClinicSnapshot(new ArrayList<>(patients.findAll()), new ArrayList<>(doctors.findAll()),
                new ArrayList<>(appointments.findAll()), new ArrayList<>(bills.findAll()));
        SerializationUtil.serialize(snapshot, file);
    }

    /**
     * Replaces the in-memory data with a binary snapshot.
     *
     * @param file the backup file
     * @return what was restored
     * @throws IOException            if reading fails or the file contains disallowed classes
     * @throws ClassNotFoundException if the file refers to unknown classes
     */
    public synchronized LoadReport restore(Path file) throws IOException, ClassNotFoundException {
        if (!Files.exists(file)) {
            throw new InvalidDataException("Backup file '" + file + "' does not exist");
        }
        ClinicSnapshot snapshot = SerializationUtil.deserialize(file, ClinicSnapshot.class);
        replaceAll(snapshot.patients(), snapshot.doctors(), snapshot.appointments(), snapshot.bills());
        return new LoadReport(snapshot.patients().size(), snapshot.doctors().size(), snapshot.appointments().size(),
                snapshot.bills().size(), List.of());
    }

    // ------------------------------------------------------------------ helpers

    private void replaceAll(List<Patient> newPatients, List<Doctor> newDoctors,
                            List<Appointment> newAppointments, List<Bill> newBills) {
        bills.clear();
        appointments.clear();
        doctors.clear();
        patients.clear();
        patients.addAll(newPatients);
        doctors.addAll(newDoctors);
        appointments.addAll(newAppointments);
        bills.addAll(newBills);
        idGenerator.syncWith(Constants.PATIENT_ID_PREFIX, patients.ids());
        idGenerator.syncWith(Constants.DOCTOR_ID_PREFIX, doctors.ids());
        idGenerator.syncWith(Constants.APPOINTMENT_ID_PREFIX, appointments.ids());
        idGenerator.syncWith(Constants.BILL_ID_PREFIX, bills.ids());
    }

    private <T> List<T> readRows(String fileName, Function<String[], T> mapper, List<String> warnings) throws IOException {
        Path file = dataDir.resolve(fileName);
        if (!Files.exists(file)) {
            warnings.add(fileName + " not found - nothing loaded from it");
            return List.of();
        }
        List<String[]> rows;
        try {
            rows = CSVUtil.read(file);
        } catch (InvalidDataException e) {
            warnings.add(fileName + " is malformed and was skipped: " + e.getMessage());
            return List.of();
        }
        List<T> result = new ArrayList<>();
        for (int i = 0; i < rows.size(); i++) {
            try {
                result.add(mapper.apply(rows.get(i)));
            } catch (RuntimeException e) {
                warnings.add(String.format("%s record %d skipped: %s", fileName, i + 1, e.getMessage()));
            }
        }
        return result;
    }

    private static <T extends Identifiable> Map<String, T> indexById(List<T> items, String fileName, List<String> warnings) {
        Map<String, T> byId = new LinkedHashMap<>();
        for (T item : items) {
            if (byId.putIfAbsent(item.getId(), item) != null) {
                warnings.add(fileName + ": duplicate ID " + item.getId() + " skipped");
            }
        }
        return byId;
    }

    private static void requireColumns(String[] row, int expected) {
        if (row.length < expected) {
            throw new InvalidDataException("expected " + expected + " columns but found " + row.length);
        }
    }

    private static String[] patientToRow(Patient p) {
        return new String[]{p.getId(), p.getName(), String.valueOf(p.getAge()), p.getPhone(), p.getEmail(),
                String.join(Constants.LIST_SEPARATOR, p.getMedicalHistory())};
    }

    private static Patient rowToPatient(String[] row) {
        requireColumns(row, PATIENT_HEADER.length);
        List<String> history = row[5].isBlank() ? List.of()
                : Arrays.asList(row[5].split(Pattern.quote(Constants.LIST_SEPARATOR)));
        return new Patient(row[0], row[1], Validator.parseInt(row[2], "Age"), row[3], row[4], history);
    }

    private static String[] doctorToRow(Doctor d) {
        return new String[]{d.getId(), d.getName(), String.valueOf(d.getAge()), d.getPhone(), d.getEmail(),
                d.getSpecialization().name(), d.getConsultationFee().toPlainString(), String.valueOf(d.getYearsOfExperience())};
    }

    private static Doctor rowToDoctor(String[] row) {
        requireColumns(row, DOCTOR_HEADER.length);
        return new Doctor(row[0], row[1], Validator.parseInt(row[2], "Age"), row[3], row[4],
                Specialization.fromString(row[5]), Validator.parseAmount(row[6], "Consultation fee"),
                Validator.parseInt(row[7], "Years of experience"));
    }

    private static String[] appointmentToRow(Appointment a) {
        return new String[]{a.getId(), a.getPatient().getId(), a.getDoctor().getId(), DateUtil.format(a.getDateTime()),
                a.getReason(), a.getStatus().name()};
    }

    private static Appointment rowToAppointment(String[] row, Map<String, Patient> patientsById, Map<String, Doctor> doctorsById) {
        requireColumns(row, APPOINTMENT_HEADER.length);
        Patient patient = patientsById.get(row[1].trim());
        if (patient == null) {
            throw new InvalidDataException("unknown patient " + row[1]);
        }
        Doctor doctor = doctorsById.get(row[2].trim());
        if (doctor == null) {
            throw new InvalidDataException("unknown doctor " + row[2]);
        }
        return new Appointment(row[0], patient, doctor, DateUtil.parseDateTime(row[3]), row[4],
                AppointmentStatus.fromString(row[5]));
    }

    private static String[] billToRow(Bill b) {
        return new String[]{b.getId(), b.getAppointmentId(), b.getPatientId(), b.getPatientName(), b.getDoctorId(),
                b.getDoctorName(), b.getConsultationFee().toPlainString(), b.getDiscount().toPlainString(),
                b.getTax().toPlainString(), b.getTotalAmount().toPlainString(), b.getPricingPolicy(),
                DateUtil.format(b.getGeneratedAt()), String.valueOf(b.isPaid()),
                b.getPaymentMethod() == null ? "" : b.getPaymentMethod().name(), DateUtil.format(b.getPaidAt())};
    }

    private static Bill rowToBill(String[] row, Map<String, Appointment> appointmentsById) {
        requireColumns(row, BILL_HEADER.length);
        if (!appointmentsById.containsKey(row[1].trim())) {
            throw new InvalidDataException("unknown appointment " + row[1]);
        }
        Bill.Builder builder = Bill.builder()
                .id(row[0])
                .appointmentId(row[1])
                .patientId(row[2])
                .patientName(row[3])
                .doctorId(row[4])
                .doctorName(row[5])
                .consultationFee(Validator.parseAmount(row[6], "Consultation fee"))
                .discount(Validator.parseAmount(row[7], "Discount"))
                .tax(Validator.parseAmount(row[8], "Tax"))
                .pricingPolicy(row[10])
                .generatedAt(DateUtil.parseDateTime(row[11]));
        if (Boolean.parseBoolean(row[12].trim())) {
            LocalDateTime paidAt = DateUtil.parseDateTime(row[14]);
            builder.paid(PaymentMethod.fromString(row[13]), paidAt);
        }
        return builder.build();
    }
}
