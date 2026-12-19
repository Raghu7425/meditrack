package com.airtribe.meditrack.service.billing;

import com.airtribe.meditrack.constants.Constants;
import com.airtribe.meditrack.interfaces.BillingStrategy;
import com.airtribe.meditrack.util.Validator;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Base class for strategies that take a fixed percentage off the fee. Subclasses only supply
 * the rate and the name, so the arithmetic lives in one place.
 */
public abstract class PercentageDiscountStrategy implements BillingStrategy {

    private final BigDecimal rate;

    /**
     * @param rate discount rate between 0 and 1, e.g. {@code 0.20} for 20%
     */
    protected PercentageDiscountStrategy(BigDecimal rate) {
        Validator.requireNonNull(rate, "Discount rate");
        if (rate.signum() < 0 || rate.compareTo(BigDecimal.ONE) > 0) {
            throw new IllegalArgumentException("Discount rate must be between 0 and 1");
        }
        this.rate = rate;
    }

    @Override
    public BigDecimal calculateDiscount(BigDecimal consultationFee) {
        return consultationFee.multiply(rate).setScale(Constants.MONEY_SCALE, RoundingMode.HALF_UP);
    }

    /** @return the rate as a whole percentage, e.g. "20" */
    protected String percentLabel() {
        return rate.movePointRight(2).stripTrailingZeros().toPlainString();
    }
}
