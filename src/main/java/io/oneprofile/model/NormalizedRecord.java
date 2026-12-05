package io.oneprofile.model;

/** A record after cleaning: lower-cased, de-punctuated, nicknames expanded, phones and emails canonicalised. */
public record NormalizedRecord(
        CustomerRecord raw,
        String first,      // canonical first name ("bob" -> "robert"), may be a single initial
        String last,
        String email,      // lower-case, gmail dots and +tags removed
        String phone,      // last 10 digits
        String street,     // abbreviations standardised ("street" -> "st")
        String zip) {

    public String id() {
        return raw.recordId();
    }
}
