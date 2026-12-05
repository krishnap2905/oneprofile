package io.oneprofile.model;

import java.time.LocalDate;

/**
 * One raw customer record as it arrives from a source system (web signup, store POS, support desk...).
 *
 * <p>{@code truePersonId} is the ground-truth identity, known only for synthetic data. It is never used
 * by the matching logic, only by the evaluator to measure accuracy.
 */
public record CustomerRecord(
        String recordId,
        String source,
        String firstName,
        String lastName,
        String email,
        String phone,
        String street,
        String city,
        String state,
        String zip,
        LocalDate createdAt,
        String truePersonId) {

    public String fullName() {
        return ((firstName == null ? "" : firstName) + " " + (lastName == null ? "" : lastName)).trim();
    }
}
