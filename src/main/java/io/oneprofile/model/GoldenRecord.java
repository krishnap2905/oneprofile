package io.oneprofile.model;

import java.util.List;

/** The single best view of one customer, built from every record in a cluster. */
public record GoldenRecord(
        String customerId,
        String firstName,
        String lastName,
        String email,
        List<String> otherEmails,
        String phone,
        String street,
        String city,
        String state,
        String zip,
        List<String> sources,
        List<String> recordIds,
        double confidence) {
}
