package com.airtribe.meditrack.constants;

import java.math.BigDecimal;
import java.time.LocalTime;

/**
 * Central place for application-wide constants.
 *
 * <p>The class is {@code final} and has a private constructor, so it can neither be extended
 * nor instantiated. Values that may be tuned at launch time are resolved exactly once, in a
 * {@code static} initialiser block that the JVM runs when it initialises this class
 * (see {@code docs/JVM_Report.md}).</p>
 */
public final class Constants {

    /** Application name shown in the console banner. */
    public static final String APP_NAME = "MediTrack";
    /** Current application version. */
    public static final String APP_VERSION = "1.0.0";

    // ------------------------------------------------------------------ identifiers
    /** Prefix of generated patient IDs, e.g. {@code P001}. */
    public static final String PATIENT_ID_PREFIX = "P";
    /** Prefix of generated doctor IDs, e.g. {@code D001}. */
    public static final String DOCTOR_ID_PREFIX = "D";
    /** Prefix of generated appointment IDs, e.g. {@code A001}. */
    public static final String APPOINTMENT_ID_PREFIX = "A";
    /** Prefix of generated bill IDs, e.g. {@code B001}. */
    public static final String BILL_ID_PREFIX = "B";
    /** Minimum number of digits in a generated identifier (zero padded). */
    public static final int ID_NUMBER_WIDTH = 3;

    // ------------------------------------------------------------------ dates & scheduling
    /** Pattern used to parse and print date-times ({@code uuuu} is required by STRICT parsing). */
    public static final String DATE_TIME_PATTERN = "uuuu-MM-dd HH:mm";
    /** Human-friendly form of {@link #DATE_TIME_PATTERN} shown in prompts. */
    public static final String DATE_TIME_HINT = "yyyy-MM-dd HH:mm";
    /** Time the clinic opens; the first slot of the day starts here. */
    public static final LocalTime CLINIC_OPENING_TIME = LocalTime.of(9, 0);
    /** Time the clinic closes; the last slot must end by this time. */
    public static final LocalTime CLINIC_CLOSING_TIME = LocalTime.of(18, 0);
    /** Length of one consultation slot. */
    public static final int SLOT_DURATION_MINUTES = 30;
    /** How far into the future an appointment may be booked. */
    public static final int MAX_BOOKING_DAYS_AHEAD = 90;
    /** How many days ahead the slot finder looks for a free slot. */
    public static final int SLOT_SEARCH_DAYS = 14;

    // ------------------------------------------------------------------ validation limits
    /** Youngest valid age for any person. */
    public static final int MIN_AGE = 0;
    /** Oldest valid age for any person. */
    public static final int MAX_AGE = 120;
    /** Youngest valid age for a doctor. */
    public static final int MIN_DOCTOR_AGE = 21;
    /** Earliest age at which a doctor's experience can start counting. */
    public static final int PRACTICE_START_AGE = 21;
    /** Upper bound for years of experience. */
    public static final int MAX_EXPERIENCE_YEARS = 60;
    /** Maximum length of a person's name. */
    public static final int MAX_NAME_LENGTH = 50;
    /** Maximum length of an appointment reason. */
    public static final int MAX_REASON_LENGTH = 200;
    /** Maximum length of a single medical history entry. */
    public static final int MAX_HISTORY_ENTRY_LENGTH = 100;
    /** Highest consultation fee accepted. */
    public static final BigDecimal MAX_CONSULTATION_FEE = new BigDecimal("100000.00");
    /** Reason stored when the user does not give one. */
    public static final String DEFAULT_APPOINTMENT_REASON = "General consultation";

    // ------------------------------------------------------------------ billing
    /** Currency code printed next to amounts. */
    public static final String CURRENCY = "INR";
    /** Tax applied to the discounted consultation fee. */
    public static final BigDecimal TAX_RATE = new BigDecimal("0.05");
    /** Discount for senior citizens. */
    public static final BigDecimal SENIOR_CITIZEN_DISCOUNT_RATE = new BigDecimal("0.20");
    /** Discount for a follow-up visit to the same doctor. */
    public static final BigDecimal FOLLOW_UP_DISCOUNT_RATE = new BigDecimal("0.30");
    /** Age from which a patient counts as a senior citizen. */
    public static final int SENIOR_CITIZEN_AGE = 60;
    /** A visit is a follow-up if the previous completed visit was at most this many days earlier. */
    public static final int FOLLOW_UP_WINDOW_DAYS = 30;
    /** Number of decimal places used for money. */
    public static final int MONEY_SCALE = 2;

    // ------------------------------------------------------------------ persistence
    /** Default folder for CSV files and backups. */
    public static final String DEFAULT_DATA_DIR = "data";
    /** CSV file holding patients. */
    public static final String PATIENTS_FILE = "patients.csv";
    /** CSV file holding doctors. */
    public static final String DOCTORS_FILE = "doctors.csv";
    /** CSV file holding appointments. */
    public static final String APPOINTMENTS_FILE = "appointments.csv";
    /** CSV file holding bills. */
    public static final String BILLS_FILE = "bills.csv";
    /** Binary (Java serialization) backup file. */
    public static final String BACKUP_FILE = "meditrack-backup.ser";
    /** Separator for multi-valued CSV cells such as medical history. */
    public static final String LIST_SEPARATOR = "|";
    /** JVM system property that overrides the data directory ({@code -Dmeditrack.dataDir=...}). */
    public static final String DATA_DIR_PROPERTY = "meditrack.dataDir";
    /** Data directory resolved at class-initialisation time. */
    public static final String DATA_DIR;

    static {
        String configured = System.getProperty(DATA_DIR_PROPERTY);
        DATA_DIR = (configured == null || configured.isBlank()) ? DEFAULT_DATA_DIR : configured.trim();
    }

    private Constants() {
        throw new AssertionError("Constants must not be instantiated");
    }
}
