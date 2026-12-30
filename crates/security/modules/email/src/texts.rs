//! What is wrong with the configuration, in all languages.

blcks_problem::texts! {
    INVALID_ADDRESSES = "email.invalid_addresses" ("addresses"),
        "The administrators must be email addresses with commas between them.",
        "Die Administratoren müssen E-Mail-Adressen mit Kommas dazwischen sein.";
    NO_ADDRESSES = "email.no_addresses" ("addresses"),
        "At least one administrator is needed.",
        "Es wird mindestens ein Administrator benötigt.";
    MAIL_SERVER_OFF = "email.mail_server_off",
        "The mail server is turned off.",
        "Der Mailserver ist ausgeschaltet.";
    MAIL_SERVER_NOT_READY = "email.mail_server_not_ready",
        "Nobody would get a code, because the configuration of the mail server cannot be used.",
        "Niemand würde einen Code bekommen, weil die Einstellungen des Mailservers nicht verwendet werden können.";
}

#[cfg(test)]
mod tests {
    #[test]
    fn api_3_the_texts_are_complete() {
        blcks_problem::check_texts(super::ALL, &["email"]);
    }
}
