package com.airtribe.meditrack.service.billing;

import com.airtribe.meditrack.constants.Constants;

/**
 * Discount for a follow-up visit: the patient completed a visit with the same doctor within
 * the last {@value Constants#FOLLOW_UP_WINDOW_DAYS} days.
 */
public class FollowUpBillingStrategy extends PercentageDiscountStrategy {

    /** Creates the strategy with the configured follow-up rate. */
    public FollowUpBillingStrategy() {
        super(Constants.FOLLOW_UP_DISCOUNT_RATE);
    }

    @Override
    public String getName() {
        return "Follow-up visit " + percentLabel() + "%";
    }
}
