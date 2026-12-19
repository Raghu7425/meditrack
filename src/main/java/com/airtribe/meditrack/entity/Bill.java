package com.airtribe.meditrack.entity;

import com.airtribe.meditrack.constants.Constants;
import com.airtribe.meditrack.exception.InvalidDataException;
import com.airtribe.meditrack.interfaces.Identifiable;
import com.airtribe.meditrack.interfaces.Payable;
import com.airtribe.meditrack.util.DateUtil;
import com.airtribe.meditrack.util.Validator;

import java.io.Serializable;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;

/**
 * The invoice for one completed {@link Appointment}.
 *
 * <p>Amounts use {@link BigDecimal} (never {@code double}) so money is exact. The total is
 * always derived as {@code fee - discount + tax}, so a bill can never be internally
 * inconsistent. Instances are created through the <b>Builder</b> pattern
 * ({@link #builder()}), which keeps the many constructor arguments readable. Only the payment
 * fields can change after creation, and only once, through {@link #pay(PaymentMethod)}.</p>
 */
public class Bill implements Payable, Identifiable, Serializable {

    private static final long serialVersionUID = 1L;

    private final String id;
    private final String appointmentId;
    private final String patientId;
    private final String patientName;
    private final String doctorId;
    private final String doctorName;
    private final BigDecimal consultationFee;
    private final BigDecimal discount;
    private final BigDecimal tax;
    private final BigDecimal totalAmount;
    private final String pricingPolicy;
    private final LocalDateTime generatedAt;
    private boolean paid;
    private PaymentMethod paymentMethod;
    private LocalDateTime paidAt;

    private Bill(Builder builder) {
        this.id = Validator.validateId(builder.id, "Bill ID");
        this.appointmentId = Validator.validateId(builder.appointmentId, "Appointment ID");
        this.patientId = Validator.validateId(builder.patientId, "Patient ID");
        this.patientName = Validator.requireNonBlank(builder.patientName, "Patient name");
        this.doctorId = Validator.validateId(builder.doctorId, "Doctor ID");
        this.doctorName = Validator.requireNonBlank(builder.doctorName, "Doctor name");
        this.consultationFee = money(builder.consultationFee, "Consultation fee");
        this.discount = money(builder.discount, "Discount");
        this.tax = money(builder.tax, "Tax");
        if (discount.compareTo(consultationFee) > 0) {
            throw new InvalidDataException("Discount cannot exceed the consultation fee");
        }
        this.totalAmount = consultationFee.subtract(discount).add(tax);
        this.pricingPolicy = Validator.requireNonBlank(builder.pricingPolicy, "Pricing policy");
        this.generatedAt = Validator.requireNonNull(builder.generatedAt, "Generated at");
        this.paid = builder.paid;
        this.paymentMethod = builder.paymentMethod;
        this.paidAt = builder.paidAt;
        if (paid && (paymentMethod == null || paidAt == null)) {
            throw new InvalidDataException("A paid bill needs a payment method and payment time");
        }
    }

    private static BigDecimal money(BigDecimal value, String field) {
        Validator.requireNonNull(value, field);
        if (value.signum() < 0) {
            throw new InvalidDataException(field + " must not be negative");
        }
        return value.setScale(Constants.MONEY_SCALE, RoundingMode.HALF_UP);
    }

    /**
     * Starts building a bill.
     *
     * @return a new builder
     */
    public static Builder builder() {
        return new Builder();
    }

    @Override
    public BigDecimal getAmountDue() {
        return paid ? BigDecimal.ZERO.setScale(Constants.MONEY_SCALE) : totalAmount;
    }

    /**
     * Records full payment. Synchronized so two threads can never both pay the same bill.
     *
     * @param method how the bill was paid
     * @throws InvalidDataException if the bill is already paid or no method is given
     */
    @Override
    public synchronized void pay(PaymentMethod method) {
        if (paid) {
            throw new InvalidDataException("Bill " + id + " is already paid");
        }
        this.paymentMethod = Validator.requireNonNull(method, "Payment method");
        this.paidAt = LocalDateTime.now();
        this.paid = true;
    }

    @Override
    public synchronized boolean isPaid() {
        return paid;
    }

    /**
     * Creates an immutable snapshot of this bill.
     *
     * @return the summary
     */
    public synchronized BillSummary toSummary() {
        List<String> lineItems = List.of(
                String.format("%-16s : %s %s", "Consultation fee", Constants.CURRENCY, consultationFee.toPlainString()),
                String.format("%-16s : %s %s (%s)", "Discount", Constants.CURRENCY, signedDiscount(), pricingPolicy),
                String.format("%-16s : %s %s", "Tax (" + taxRatePercent() + "%)", Constants.CURRENCY, tax.toPlainString()));
        return new BillSummary(id, patientName, doctorName, totalAmount, paid, generatedAt, lineItems);
    }

    /** @return a printable invoice */
    public synchronized String toInvoiceString() {
        String line = "-".repeat(50);
        StringBuilder text = new StringBuilder();
        text.append(line).append('\n');
        text.append(String.format(" INVOICE %-8s              Appointment %s%n", id, appointmentId));
        text.append(String.format(" Patient : %s (%s)%n", patientName, patientId));
        text.append(String.format(" Doctor  : %s (%s)%n", doctorName, doctorId));
        text.append(String.format(" Date    : %s%n", DateUtil.format(generatedAt)));
        text.append(line).append('\n');
        text.append(amountLine("Consultation fee", consultationFee.toPlainString()));
        text.append(amountLine("Discount (" + pricingPolicy + ")", signedDiscount()));
        text.append(amountLine("Tax (" + taxRatePercent() + "%)", tax.toPlainString()));
        text.append(line).append('\n');
        text.append(amountLine("TOTAL", totalAmount.toPlainString()));
        text.append(String.format(" Status  : %s%s%n", getPaymentStatus(),
                paid ? " via " + paymentMethod + " on " + DateUtil.format(paidAt) : ""));
        text.append(line);
        return text.toString();
    }

    /** @return one formatted table row */
    public synchronized String toDisplayString() {
        return String.format("%-5s | %-5s | %-20s | %-22s | %s %9s | %s", id, appointmentId, patientName, doctorName,
                Constants.CURRENCY, totalAmount.toPlainString(), getPaymentStatus());
    }

    private static String amountLine(String label, String amount) {
        return String.format(" %-32s %s %10s%n", label, Constants.CURRENCY, amount);
    }

    /** Discount shown as a deduction ("-160.00"), or "0.00" when there is none. */
    private String signedDiscount() {
        return discount.signum() == 0 ? discount.toPlainString() : "-" + discount.toPlainString();
    }

    private static String taxRatePercent() {
        return Constants.TAX_RATE.movePointRight(2).stripTrailingZeros().toPlainString();
    }

    @Override
    public String getId() {
        return id;
    }

    /** @return the billed appointment's ID */
    public String getAppointmentId() {
        return appointmentId;
    }

    /** @return the patient's ID */
    public String getPatientId() {
        return patientId;
    }

    /** @return the patient's name at billing time */
    public String getPatientName() {
        return patientName;
    }

    /** @return the doctor's ID */
    public String getDoctorId() {
        return doctorId;
    }

    /** @return the doctor's name at billing time */
    public String getDoctorName() {
        return doctorName;
    }

    /** @return the fee before discount */
    public BigDecimal getConsultationFee() {
        return consultationFee;
    }

    /** @return the discount */
    public BigDecimal getDiscount() {
        return discount;
    }

    /** @return the tax */
    public BigDecimal getTax() {
        return tax;
    }

    /** @return fee - discount + tax */
    public BigDecimal getTotalAmount() {
        return totalAmount;
    }

    /** @return the name of the pricing policy that set the discount */
    public String getPricingPolicy() {
        return pricingPolicy;
    }

    /** @return when the bill was generated */
    public LocalDateTime getGeneratedAt() {
        return generatedAt;
    }

    /** @return the payment method, or {@code null} if unpaid */
    public synchronized PaymentMethod getPaymentMethod() {
        return paymentMethod;
    }

    /** @return when the bill was paid, or {@code null} if unpaid */
    public synchronized LocalDateTime getPaidAt() {
        return paidAt;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof Bill)) {
            return false;
        }
        return id.equals(((Bill) other).id);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id);
    }

    @Override
    public String toString() {
        return "Bill{id='" + id + "', appointment=" + appointmentId + ", total=" + totalAmount.toPlainString()
                + ", status=" + getPaymentStatus() + "}";
    }

    /**
     * Builder for {@link Bill}: named, chainable setters instead of a 15-argument constructor.
     * {@link #build()} validates everything at once.
     */
    public static final class Builder {
        private String id;
        private String appointmentId;
        private String patientId;
        private String patientName;
        private String doctorId;
        private String doctorName;
        private BigDecimal consultationFee;
        private BigDecimal discount = BigDecimal.ZERO;
        private BigDecimal tax = BigDecimal.ZERO;
        private String pricingPolicy = "Standard";
        private LocalDateTime generatedAt = LocalDateTime.now();
        private boolean paid;
        private PaymentMethod paymentMethod;
        private LocalDateTime paidAt;

        private Builder() {
        }

        /** @param value bill ID @return this builder */
        public Builder id(String value) {
            this.id = value;
            return this;
        }

        /**
         * Copies appointment, patient and doctor details from an appointment.
         *
         * @param appointment the billed appointment
         * @return this builder
         */
        public Builder appointment(Appointment appointment) {
            this.appointmentId = appointment.getId();
            this.patientId = appointment.getPatient().getId();
            this.patientName = appointment.getPatient().getName();
            this.doctorId = appointment.getDoctor().getId();
            this.doctorName = appointment.getDoctor().getName();
            return this;
        }

        /** @param value appointment ID @return this builder */
        public Builder appointmentId(String value) {
            this.appointmentId = value;
            return this;
        }

        /** @param value patient ID @return this builder */
        public Builder patientId(String value) {
            this.patientId = value;
            return this;
        }

        /** @param value patient name @return this builder */
        public Builder patientName(String value) {
            this.patientName = value;
            return this;
        }

        /** @param value doctor ID @return this builder */
        public Builder doctorId(String value) {
            this.doctorId = value;
            return this;
        }

        /** @param value doctor name @return this builder */
        public Builder doctorName(String value) {
            this.doctorName = value;
            return this;
        }

        /** @param value fee before discount @return this builder */
        public Builder consultationFee(BigDecimal value) {
            this.consultationFee = value;
            return this;
        }

        /** @param value discount @return this builder */
        public Builder discount(BigDecimal value) {
            this.discount = value;
            return this;
        }

        /** @param value tax @return this builder */
        public Builder tax(BigDecimal value) {
            this.tax = value;
            return this;
        }

        /** @param value pricing policy name @return this builder */
        public Builder pricingPolicy(String value) {
            this.pricingPolicy = value;
            return this;
        }

        /** @param value generation time @return this builder */
        public Builder generatedAt(LocalDateTime value) {
            this.generatedAt = value;
            return this;
        }

        /**
         * Marks the bill as already paid (used when loading saved data).
         *
         * @param method payment method
         * @param at     payment time
         * @return this builder
         */
        public Builder paid(PaymentMethod method, LocalDateTime at) {
            this.paid = true;
            this.paymentMethod = method;
            this.paidAt = at;
            return this;
        }

        /**
         * Validates the collected values and creates the bill.
         *
         * @return the bill
         */
        public Bill build() {
            return new Bill(this);
        }
    }
}
