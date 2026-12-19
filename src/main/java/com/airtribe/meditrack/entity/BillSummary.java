package com.airtribe.meditrack.entity;

import com.airtribe.meditrack.constants.Constants;
import com.airtribe.meditrack.util.DateUtil;
import com.airtribe.meditrack.util.Validator;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;

/**
 * Immutable, read-only summary of a {@link Bill}.
 *
 * <p>How immutability is guaranteed:</p>
 * <ol>
 *   <li>the class is {@code final}, so no subclass can add mutable state;</li>
 *   <li>every field is {@code private final} and there are no setters;</li>
 *   <li>field types are themselves immutable ({@code String}, {@code BigDecimal},
 *       {@code LocalDateTime}) or defensively copied ({@code List.copyOf} makes an
 *       unmodifiable copy, so changes to the caller's list cannot leak in);</li>
 *   <li>"modification" returns a new instance ({@link #withPaid(boolean)}).</li>
 * </ol>
 * Immutable objects are automatically thread-safe and can be shared freely.
 */
public final class BillSummary {

    private final String billId;
    private final String patientName;
    private final String doctorName;
    private final BigDecimal totalAmount;
    private final boolean paid;
    private final LocalDateTime generatedAt;
    private final List<String> lineItems;

    /**
     * Creates a summary.
     *
     * @param billId      bill ID
     * @param patientName patient name
     * @param doctorName  doctor name
     * @param totalAmount amount payable
     * @param paid        whether it has been paid
     * @param generatedAt when the bill was generated
     * @param lineItems   printable line items (copied)
     */
    public BillSummary(String billId, String patientName, String doctorName, BigDecimal totalAmount,
                       boolean paid, LocalDateTime generatedAt, List<String> lineItems) {
        this.billId = Validator.requireNonBlank(billId, "Bill ID");
        this.patientName = Validator.requireNonBlank(patientName, "Patient name");
        this.doctorName = Validator.requireNonBlank(doctorName, "Doctor name");
        this.totalAmount = Validator.requireNonNull(totalAmount, "Total amount");
        this.paid = paid;
        this.generatedAt = Validator.requireNonNull(generatedAt, "Generated at");
        this.lineItems = List.copyOf(Validator.requireNonNull(lineItems, "Line items"));
    }

    /** @return the bill ID */
    public String getBillId() {
        return billId;
    }

    /** @return the patient name */
    public String getPatientName() {
        return patientName;
    }

    /** @return the doctor name */
    public String getDoctorName() {
        return doctorName;
    }

    /** @return the amount payable */
    public BigDecimal getTotalAmount() {
        return totalAmount;
    }

    /** @return whether the bill was paid when the summary was taken */
    public boolean isPaid() {
        return paid;
    }

    /** @return when the bill was generated */
    public LocalDateTime getGeneratedAt() {
        return generatedAt;
    }

    /** @return the line items (unmodifiable) */
    public List<String> getLineItems() {
        return lineItems;
    }

    /**
     * Returns a copy with a different paid flag; this instance is unchanged.
     *
     * @param newPaid the paid flag of the copy
     * @return a new summary
     */
    public BillSummary withPaid(boolean newPaid) {
        return new BillSummary(billId, patientName, doctorName, totalAmount, newPaid, generatedAt, lineItems);
    }

    /** @return a multi-line, printable summary */
    public String toDisplayString() {
        StringBuilder text = new StringBuilder();
        text.append("Bill summary ").append(billId).append(" (").append(DateUtil.format(generatedAt)).append(")\n");
        text.append("  Patient : ").append(patientName).append('\n');
        text.append("  Doctor  : ").append(doctorName).append('\n');
        lineItems.forEach(item -> text.append("  - ").append(item).append('\n'));
        text.append("  Total   : ").append(Constants.CURRENCY).append(' ').append(totalAmount.toPlainString())
                .append(" [").append(paid ? "PAID" : "UNPAID").append(']');
        return text.toString();
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof BillSummary)) {
            return false;
        }
        BillSummary that = (BillSummary) other;
        return paid == that.paid && billId.equals(that.billId) && patientName.equals(that.patientName)
                && doctorName.equals(that.doctorName) && totalAmount.compareTo(that.totalAmount) == 0
                && generatedAt.equals(that.generatedAt) && lineItems.equals(that.lineItems);
    }

    @Override
    public int hashCode() {
        return Objects.hash(billId, patientName, doctorName, totalAmount.stripTrailingZeros(), paid, generatedAt, lineItems);
    }

    @Override
    public String toString() {
        return "BillSummary{billId='" + billId + "', patient='" + patientName + "', doctor='" + doctorName
                + "', total=" + totalAmount.toPlainString() + ", paid=" + paid + "}";
    }
}
