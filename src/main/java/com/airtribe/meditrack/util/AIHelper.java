package com.airtribe.meditrack.util;

import com.airtribe.meditrack.constants.Constants;
import com.airtribe.meditrack.entity.Doctor;
import com.airtribe.meditrack.entity.Specialization;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Rule-based "smart assistant" (the optional AIHelper of the assignment).
 *
 * <p>It does not call any external AI service: it scores the symptom text against keyword
 * lists per specialization, flags symptoms that need urgent care, recommends doctors and finds
 * the next free slot. Being rule-based makes every suggestion explainable and testable. It is
 * advisory only and not a medical diagnosis.</p>
 */
public final class AIHelper {

    /** Children younger than this are steered to pediatrics. */
    public static final int PEDIATRIC_AGE_LIMIT = 14;

    private static final Map<Specialization, List<Pattern>> KEYWORDS = new EnumMap<>(Specialization.class);
    private static final List<Pattern> URGENT_PATTERNS;

    static {
        register(Specialization.GENERAL_MEDICINE, "fever", "cold", "cough", "fatigue", "flu", "weakness",
                "body ache", "vomiting", "nausea", "diarrhea", "infection", "tired");
        register(Specialization.CARDIOLOGY, "chest pain", "palpitation", "heart", "blood pressure",
                "hypertension", "breathlessness", "shortness of breath", "irregular heartbeat");
        register(Specialization.DERMATOLOGY, "rash", "itch", "itching", "itchy", "acne", "skin", "eczema",
                "hair loss", "psoriasis", "pimple");
        register(Specialization.NEUROLOGY, "headache", "migraine", "seizure", "dizziness", "dizzy", "numbness",
                "tremor", "memory loss", "stroke", "fainting");
        register(Specialization.ORTHOPEDICS, "fracture", "joint pain", "back pain", "knee", "sprain",
                "shoulder pain", "arthritis", "bone", "neck pain", "ankle");
        register(Specialization.PEDIATRICS, "child", "infant", "baby", "vaccination", "toddler", "newborn");
        register(Specialization.ENT, "ear", "ear pain", "sore throat", "throat", "sinus", "hearing loss",
                "tonsil", "nosebleed", "blocked nose");
        register(Specialization.GYNECOLOGY, "pregnancy", "pregnant", "menstrual", "period pain", "pcos", "prenatal");

        URGENT_PATTERNS = compile("chest pain", "difficulty breathing", "shortness of breath", "unconscious",
                "severe bleeding", "seizure", "stroke", "fainting");
    }

    private AIHelper() {
        throw new AssertionError("AIHelper must not be instantiated");
    }

    private static void register(Specialization specialization, String... keywords) {
        KEYWORDS.put(specialization, compile(keywords));
    }

    /** Whole-word, case-insensitive pattern that also matches simple plurals (rash -> rashes). */
    private static List<Pattern> compile(String... keywords) {
        List<Pattern> patterns = new ArrayList<>();
        for (String keyword : keywords) {
            patterns.add(Pattern.compile("\\b" + Pattern.quote(keyword) + "(s|es)?\\b", Pattern.CASE_INSENSITIVE));
        }
        return Collections.unmodifiableList(patterns);
    }

    /**
     * Result of analysing symptoms.
     *
     * @param recommendedSpecializations best match first; never empty
     * @param scores                     keyword hits per specialization (only those with hits)
     * @param urgent                     {@code true} if the symptoms suggest an emergency
     * @param advice                     human-readable advice
     */
    public record SymptomAnalysis(List<Specialization> recommendedSpecializations,
                                  Map<Specialization, Integer> scores, boolean urgent, String advice) {

        /** @return the best matching specialization */
        public Specialization primary() {
            return recommendedSpecializations.get(0);
        }
    }

    /**
     * Analyses free-text symptoms.
     *
     * @param symptoms e.g. "itchy rash on both arms"
     * @return the analysis
     */
    public static SymptomAnalysis analyzeSymptoms(String symptoms) {
        String text = Validator.requireNonBlank(symptoms, "Symptoms").toLowerCase(Locale.ROOT);

        Map<Specialization, Integer> scores = new EnumMap<>(Specialization.class);
        KEYWORDS.forEach((specialization, patterns) -> {
            int hits = (int) patterns.stream().filter(p -> p.matcher(text).find()).count();
            if (hits > 0) {
                scores.put(specialization, hits);
            }
        });

        List<Specialization> ranked = scores.entrySet().stream()
                .sorted(Map.Entry.<Specialization, Integer>comparingByValue().reversed()
                        .thenComparing(Map.Entry.comparingByKey()))
                .map(Map.Entry::getKey)
                .collect(Collectors.toCollection(ArrayList::new));

        boolean urgent = URGENT_PATTERNS.stream().anyMatch(p -> p.matcher(text).find());
        String advice;
        if (ranked.isEmpty()) {
            ranked.add(Specialization.GENERAL_MEDICINE);
            advice = "No specific pattern recognised - start with a General Medicine consultation.";
        } else {
            advice = "Symptoms best match " + ranked.get(0).getDisplayName() + ".";
        }
        if (urgent) {
            advice = "These symptoms can be serious. Seek emergency care immediately if they are severe. " + advice;
        }
        return new SymptomAnalysis(List.copyOf(ranked), Collections.unmodifiableMap(scores), urgent, advice);
    }

    /**
     * Overload that also uses the patient's age: young children go to pediatrics first.
     *
     * @param symptoms   free-text symptoms
     * @param patientAge the patient's age
     * @return the analysis
     */
    public static SymptomAnalysis analyzeSymptoms(String symptoms, int patientAge) {
        SymptomAnalysis base = analyzeSymptoms(symptoms);
        if (patientAge >= PEDIATRIC_AGE_LIMIT || base.primary() == Specialization.PEDIATRICS) {
            return base;
        }
        List<Specialization> ranked = new ArrayList<>(base.recommendedSpecializations());
        ranked.remove(Specialization.PEDIATRICS);
        ranked.add(0, Specialization.PEDIATRICS);
        String advice = base.advice() + " Patient is a child, so Pediatrics is recommended first.";
        return new SymptomAnalysis(List.copyOf(ranked), base.scores(), base.urgent(), advice);
    }

    /**
     * Recommends doctors for an analysis: doctors of the best-ranked specialization that has
     * at least one doctor, most experienced first, cheaper first on ties. Falls back to
     * General Medicine when no specialist is registered.
     *
     * @param analysis the symptom analysis
     * @param doctors  all registered doctors
     * @return recommended doctors, possibly empty
     */
    public static List<Doctor> recommendDoctors(SymptomAnalysis analysis, Collection<Doctor> doctors) {
        Comparator<Doctor> bestFirst = Comparator.comparingInt(Doctor::getYearsOfExperience).reversed()
                .thenComparing(Doctor::getConsultationFee)
                .thenComparing(Doctor::getId, IdGenerator.ID_ORDER);
        List<Specialization> order = new ArrayList<>(analysis.recommendedSpecializations());
        if (!order.contains(Specialization.GENERAL_MEDICINE)) {
            order.add(Specialization.GENERAL_MEDICINE);
        }
        for (Specialization specialization : order) {
            List<Doctor> matches = doctors.stream()
                    .filter(d -> d.getSpecialization() == specialization)
                    .sorted(bestFirst)
                    .toList();
            if (!matches.isEmpty()) {
                return matches;
            }
        }
        return List.of();
    }

    /**
     * Finds the first slot at or after {@code from} for which {@code isFree} is true, looking
     * at most {@value Constants#SLOT_SEARCH_DAYS} days ahead. The predicate keeps this helper
     * independent of the service layer.
     *
     * @param from   earliest acceptable start
     * @param isFree tells whether a slot start is free
     * @return the first free slot, if any
     */
    public static Optional<LocalDateTime> suggestNextSlot(LocalDateTime from, Predicate<LocalDateTime> isFree) {
        LocalDateTime limit = from.plusDays(Constants.SLOT_SEARCH_DAYS);
        LocalDateTime candidate = DateUtil.nextSlot(from);
        while (!candidate.isAfter(limit)) {
            if (isFree.test(candidate)) {
                return Optional.of(candidate);
            }
            candidate = DateUtil.nextSlot(candidate.plusMinutes(Constants.SLOT_DURATION_MINUTES));
        }
        return Optional.empty();
    }
}
