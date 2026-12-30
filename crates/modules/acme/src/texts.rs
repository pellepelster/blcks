//! What is wrong with the configuration, in all languages.

blcks_problem::texts! {
    NO_DOMAIN = "acme.no_domain" ("domain"),
        "A domain is needed to use HTTPS.",
        "Für HTTPS wird eine Domain benötigt.";
    TOO_LONG_DOMAIN = "acme.too_long_domain" ("domain"),
        "The domain is too long.",
        "Die Domain ist zu lang.";
    INCOMPLETE_DOMAIN = "acme.incomplete_domain" ("domain"),
        "The domain must be a full name, e.g. blcks.example.org.",
        "Die Domain muss ein vollständiger Name sein, z. B. blcks.example.org.";
    INVALID_DOMAIN = "acme.invalid_domain" ("domain"),
        "The domain must be a full name without other characters, e.g. blcks.example.org.",
        "Die Domain muss ein vollständiger Name ohne andere Zeichen sein, z. B. blcks.example.org.";
    TERMS_NOT_ACCEPTED = "acme.terms_not_accepted" ("accept-terms"),
        "The terms of Let's Encrypt have to be accepted.",
        "Die Bedingungen von Let's Encrypt müssen akzeptiert werden.";
    INVALID_EMAIL = "acme.invalid_email" ("email"),
        "The email address is not valid.",
        "Die E-Mail-Adresse ist nicht gültig.";
}

#[cfg(test)]
mod tests {
    #[test]
    fn api_3_the_texts_are_complete() {
        blcks_problem::check_texts(super::ALL, &["acme"]);
    }
}
