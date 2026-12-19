package com.airtribe.meditrack.service.billing;

import com.airtribe.meditrack.constants.Constants;
import com.airtribe.meditrack.entity.Appointment;
import com.airtribe.meditrack.entity.Bill;
import com.airtribe.meditrack.entity.Patient;
import com.airtribe.meditrack.interfaces.BillingStrategy;
import com.airtribe.meditrack.util.Validator;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Factory pattern: hides <em>which</em> {@link BillingStrategy} applies and <em>how</em> a
 * {@link Bill} is assembled. When several discounts apply, the patient gets the single most
 * favourable one (discounts are not stacked).
 */
public final class BillFactory {

    private static final BillingStrategy STANDARD = new StandardBillingStrategy();
    private static final BillingStrategy SENIOR_CITIZEN = new SeniorCitizenBillingStrategy();
    private static final BillingStrategy FOLLOW_UP = new FollowUpBillingStrategy();

    private BillFactory() {
        throw new AssertionError("BillFactory must not be instantiated");
    }

    /**
     * Picks the pricing strategy giving the largest discount among those the patient qualifies for.
     *
     * @param patient         the patient
     * @param consultationFee the fee being discounted
     * @param followUpVisit   whether this visit is a follow-up
     * @return the chosen strategy
     */
    public static BillingStrategy selectStrategy(Patient patient, BigDecimal consultationFee, boolean followUpVisit) {
        List<BillingStrategy> eligible = new ArrayList<>();
        eligible.add(STANDARD);
        if (patient.isSeniorCitizen()) {
            eligible.add(SENIOR_CITIZEN);
        }
        if (followUpVisit) {
            eligible.add(FOLLOW_UP);
        }
        return eligible.stream()
                .max(Comparator.comparing((BillingStrategy s) -> s.calculateDiscount(consultationFee)))
                .orElse(STANDARD);
    }

    /**
     * Creates the bill for a completed appointment:
     * {@code total = fee - discount + tax}, where {@code tax = (fee - discount) x TAX_RATE}.
     *
     * @param billId        the new bill's ID
     * @param appointment   the completed appointment
     * @param followUpVisit whether this visit is a follow-up
     * @return the bill
     */
    public static Bill createBill(String billId, Appointment appointment, boolean followUpVisit) {
        Validator.requireNonNull(appointment, "Appointment");
        BigDecimal fee = appointment.getDoctor().getConsultationFee();
        BillingStrategy strategy = selectStrategy(appointment.getPatient(), fee, followUpVisit);
        BigDecimal discount = strategy.calculateDiscount(fee).setScale(Constants.MONEY_SCALE, RoundingMode.HALF_UP);
        BigDecimal tax = fee.subtract(discount).multiply(Constants.TAX_RATE).setScale(Constants.MONEY_SCALE, RoundingMode.HALF_UP);
        return Bill.builder()
                .id(billId)
                .appointment(appointment)
                .consultationFee(fee)
                .discount(discount)
                .tax(tax)
                .pricingPolicy(strategy.getName())
                .generatedAt(LocalDateTime.now())
                .build();
    }
}
