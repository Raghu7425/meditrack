package com.airtribe.meditrack.service;

import com.airtribe.meditrack.constants.Constants;
import com.airtribe.meditrack.entity.Appointment;
import com.airtribe.meditrack.entity.AppointmentStatus;
import com.airtribe.meditrack.entity.Bill;
import com.airtribe.meditrack.entity.Doctor;
import com.airtribe.meditrack.entity.Patient;
import com.airtribe.meditrack.entity.Specialization;
import com.airtribe.meditrack.util.Validator;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.stream.Collectors;

/**
 * Read-only reports built with the Streams API: grouping, partitioning, averaging and reducing.
 */
public class AnalyticsService {

    private final PatientService patientService;
    private final DoctorService doctorService;
    private final AppointmentService appointmentService;
    private final BillingService billingService;

    /**
     * Creates the service.
     *
     * @param patientService     patient data
     * @param doctorService      doctor data
     * @param appointmentService appointment data
     * @param billingService     billing data
     */
    public AnalyticsService(PatientService patientService, DoctorService doctorService,
                            AppointmentService appointmentService, BillingService billingService) {
        this.patientService = Validator.requireNonNull(patientService, "Patient service");
        this.doctorService = Validator.requireNonNull(doctorService, "Doctor service");
        this.appointmentService = Validator.requireNonNull(appointmentService, "Appointment service");
        this.billingService = Validator.requireNonNull(billingService, "Billing service");
    }

    /** @return number of appointments per status; every status is present, possibly with 0 */
    public Map<AppointmentStatus, Long> appointmentsByStatus() {
        Map<AppointmentStatus, Long> counts = appointmentService.getAllAppointments().stream()
                .collect(Collectors.groupingBy(Appointment::getStatus,
                        () -> new EnumMap<>(AppointmentStatus.class), Collectors.counting()));
        Arrays.stream(AppointmentStatus.values()).forEach(status -> counts.putIfAbsent(status, 0L));
        return counts;
    }

    /** @return non-cancelled appointments per doctor, keyed "D001 Dr. Name", sorted by key */
    public Map<String, Long> appointmentsPerDoctor() {
        return appointmentService.getAllAppointments().stream()
                .filter(a -> a.getStatus() != AppointmentStatus.CANCELLED)
                .collect(Collectors.groupingBy(a -> a.getDoctor().getId() + " " + a.getDoctor().getName(),
                        TreeMap::new, Collectors.counting()));
    }

    /** @return average consultation fee per specialization that has doctors */
    public Map<Specialization, Double> averageFeeBySpecialization() {
        return doctorService.getAllDoctors().stream()
                .collect(Collectors.groupingBy(Doctor::getSpecialization, () -> new EnumMap<>(Specialization.class),
                        Collectors.averagingDouble(d -> d.getConsultationFee().doubleValue())));
    }

    /** @return doctor names grouped by specialization */
    public Map<Specialization, List<String>> doctorsBySpecialization() {
        return doctorService.getAllDoctors().stream()
                .collect(Collectors.groupingBy(Doctor::getSpecialization, () -> new EnumMap<>(Specialization.class),
                        Collectors.mapping(Doctor::getName, Collectors.toList())));
    }

    /** @return patient counts partitioned into senior citizens ({@code true}) and others */
    public Map<Boolean, Long> patientsBySeniorStatus() {
        return patientService.getAllPatients().stream()
                .collect(Collectors.partitioningBy(Patient::isSeniorCitizen, Collectors.counting()));
    }

    /** @return average patient age, or 0 when there are no patients */
    public double averagePatientAge() {
        return patientService.getAllPatients().stream().mapToInt(Patient::getAge).average().orElse(0);
    }

    /** @return total of all paid bills */
    public BigDecimal totalRevenue() {
        return billingService.getPaidBills().stream().map(Bill::getTotalAmount).reduce(money(0), BigDecimal::add);
    }

    /** @return total of all unpaid bills */
    public BigDecimal outstandingAmount() {
        return billingService.getUnpaidBills().stream().map(Bill::getAmountDue).reduce(money(0), BigDecimal::add);
    }

    /** @return the doctor with the most non-cancelled appointments, with the count */
    public Optional<Map.Entry<Doctor, Long>> busiestDoctor() {
        return appointmentService.getAllAppointments().stream()
                .filter(a -> a.getStatus() != AppointmentStatus.CANCELLED)
                .collect(Collectors.groupingBy(Appointment::getDoctor, Collectors.counting()))
                .entrySet().stream()
                .max(Map.Entry.<Doctor, Long>comparingByValue()
                        .thenComparing(e -> e.getKey().getId(), Comparator.reverseOrder()));
    }

    /** @return a printable multi-line report */
    public String buildReport() {
        String rule = "=".repeat(52);
        StringBuilder report = new StringBuilder();
        report.append(rule).append('\n').append(" CLINIC REPORT\n").append(rule).append('\n');

        Map<Boolean, Long> seniors = patientsBySeniorStatus();
        report.append(String.format(" Patients            : %d (senior citizens: %d, average age: %.1f)%n",
                patientService.count(), seniors.getOrDefault(true, 0L), averagePatientAge()));
        report.append(String.format(" Doctors             : %d%n", doctorService.count()));

        String statusLine = appointmentsByStatus().entrySet().stream()
                .map(e -> e.getKey() + "=" + e.getValue())
                .collect(Collectors.joining(", "));
        report.append(String.format(" Appointments        : %d (%s)%n", appointmentService.count(), statusLine));
        report.append(String.format(" Bills               : %d (paid: %d, unpaid: %d)%n", billingService.getAllBills().size(),
                billingService.getPaidBills().size(), billingService.getUnpaidBills().size()));
        report.append(String.format(" Revenue collected   : %s %s%n", Constants.CURRENCY, totalRevenue().toPlainString()));
        report.append(String.format(" Outstanding amount  : %s %s%n", Constants.CURRENCY, outstandingAmount().toPlainString()));

        report.append("\n Appointments per doctor (excluding cancelled):\n");
        Map<String, Long> perDoctor = appointmentsPerDoctor();
        if (perDoctor.isEmpty()) {
            report.append("   (none)\n");
        }
        perDoctor.forEach((doctor, count) -> report.append(String.format("   %-32s %3d%n", doctor, count)));

        report.append("\n Average consultation fee by specialization:\n");
        Map<Specialization, Double> fees = averageFeeBySpecialization();
        if (fees.isEmpty()) {
            report.append("   (no doctors)\n");
        }
        fees.forEach((specialization, fee) -> report.append(String.format("   %-20s %s %10.2f%n",
                specialization.getDisplayName(), Constants.CURRENCY, fee)));

        report.append('\n');
        report.append(busiestDoctor()
                .map(e -> String.format(" Busiest doctor      : %s (%d appointment(s))%n", e.getKey().getName(), e.getValue()))
                .orElse(" Busiest doctor      : n/a\n"));
        report.append(rule);
        return report.toString();
    }

    private static BigDecimal money(long value) {
        return BigDecimal.valueOf(value).setScale(Constants.MONEY_SCALE);
    }
}
