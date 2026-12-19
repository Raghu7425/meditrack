package com.airtribe.meditrack.service;

import com.airtribe.meditrack.constants.Constants;
import com.airtribe.meditrack.entity.Appointment;
import com.airtribe.meditrack.entity.AppointmentStatus;
import com.airtribe.meditrack.entity.Bill;
import com.airtribe.meditrack.entity.BillSummary;
import com.airtribe.meditrack.entity.PaymentMethod;
import com.airtribe.meditrack.exception.AppointmentNotFoundException;
import com.airtribe.meditrack.exception.InvalidDataException;
import com.airtribe.meditrack.service.billing.BillFactory;
import com.airtribe.meditrack.util.DataStore;
import com.airtribe.meditrack.util.IdGenerator;
import com.airtribe.meditrack.util.Validator;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * Generates bills for completed appointments and records payments. Kept separate from
 * {@link AppointmentService} (single responsibility): scheduling rules and money rules change
 * for different reasons.
 */
public class BillingService {

    private final DataStore<Bill> store;
    private final AppointmentService appointmentService;
    private final IdGenerator idGenerator;

    /**
     * Creates the service with the shared ID generator.
     *
     * @param store              where bills are kept
     * @param appointmentService appointment lookups
     */
    public BillingService(DataStore<Bill> store, AppointmentService appointmentService) {
        this(store, appointmentService, IdGenerator.getInstance());
    }

    /**
     * Creates the service.
     *
     * @param store              where bills are kept
     * @param appointmentService appointment lookups
     * @param idGenerator        ID source
     */
    public BillingService(DataStore<Bill> store, AppointmentService appointmentService, IdGenerator idGenerator) {
        this.store = Validator.requireNonNull(store, "Bill store");
        this.appointmentService = Validator.requireNonNull(appointmentService, "Appointment service");
        this.idGenerator = Validator.requireNonNull(idGenerator, "ID generator");
    }

    /**
     * Generates the bill for a completed appointment (at most one bill per appointment).
     *
     * @param appointmentId the appointment ID
     * @return the new bill
     * @throws AppointmentNotFoundException if the appointment does not exist
     * @throws InvalidDataException         if it is not completed or already billed
     */
    public synchronized Bill generateBill(String appointmentId) throws AppointmentNotFoundException {
        Appointment appointment = appointmentService.getAppointment(appointmentId);
        if (appointment.getStatus() != AppointmentStatus.COMPLETED) {
            throw new InvalidDataException("A bill can only be generated for a COMPLETED appointment; "
                    + appointment.getId() + " is " + appointment.getStatus());
        }
        Optional<Bill> existing = findBillForAppointment(appointment.getId());
        if (existing.isPresent()) {
            throw new InvalidDataException("Appointment " + appointment.getId() + " is already billed (" + existing.get().getId() + ")");
        }
        Bill bill = BillFactory.createBill(idGenerator.nextBillId(), appointment, isFollowUpVisit(appointment));
        return store.add(bill);
    }

    /**
     * A follow-up visit is one where the same patient completed an earlier visit with the same
     * doctor within the follow-up window.
     *
     * @param appointment the visit being billed
     * @return {@code true} if it is a follow-up
     */
    public boolean isFollowUpVisit(Appointment appointment) {
        LocalDateTime visit = appointment.getDateTime();
        LocalDateTime windowStart = visit.minusDays(Constants.FOLLOW_UP_WINDOW_DAYS);
        return appointmentService.getAppointmentsForPatient(appointment.getPatient().getId()).stream()
                .filter(other -> !other.getId().equals(appointment.getId()))
                .filter(other -> other.getStatus() == AppointmentStatus.COMPLETED)
                .filter(other -> other.getDoctor().getId().equals(appointment.getDoctor().getId()))
                .anyMatch(other -> other.getDateTime().isBefore(visit) && !other.getDateTime().isBefore(windowStart));
    }

    /**
     * Records full payment of a bill.
     *
     * @param billId the bill ID
     * @param method the payment method
     * @return the paid bill
     */
    public Bill payBill(String billId, PaymentMethod method) {
        Bill bill = getBill(billId);
        bill.pay(method);
        return bill;
    }

    /**
     * Returns the bill or fails with a clear message.
     *
     * @param billId the bill ID
     * @return the bill
     */
    public Bill getBill(String billId) {
        return store.findById(Validator.normalizeId(billId))
                .orElseThrow(() -> new InvalidDataException("No bill found with ID '" + billId + "'"));
    }

    /**
     * @param appointmentId the appointment ID
     * @return the bill for that appointment, if one was generated
     */
    public Optional<Bill> findBillForAppointment(String appointmentId) {
        String id = Validator.normalizeId(appointmentId);
        return store.stream().filter(b -> b.getAppointmentId().equals(id)).findFirst();
    }

    /**
     * @param billId the bill ID
     * @return an immutable summary of the bill
     */
    public BillSummary getBillSummary(String billId) {
        return getBill(billId).toSummary();
    }

    /** @return all bills sorted by ID */
    public List<Bill> getAllBills() {
        return store.findAll();
    }

    /** @return bills not yet paid, sorted by ID */
    public List<Bill> getUnpaidBills() {
        return store.findAll(b -> !b.isPaid());
    }

    /** @return paid bills, sorted by ID */
    public List<Bill> getPaidBills() {
        return store.findAll(Bill::isPaid);
    }
}
