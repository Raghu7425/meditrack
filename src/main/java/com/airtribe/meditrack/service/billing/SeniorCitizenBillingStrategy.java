package com.airtribe.meditrack.service.billing;

import com.airtribe.meditrack.constants.Constants;

/** Discount for patients aged {@value Constants#SENIOR_CITIZEN_AGE} or older. */
public class SeniorCitizenBillingStrategy extends PercentageDiscountStrategy {

    /** Creates the strategy with the configured senior citizen rate. */
    public SeniorCitizenBillingStrategy() {
        super(Constants.SENIOR_CITIZEN_DISCOUNT_RATE);
    }

    @Override
    public String getName() {
        return "Senior citizen " + percentLabel() + "%";
    }
}
