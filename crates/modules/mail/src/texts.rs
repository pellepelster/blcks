//! What is wrong with the configuration, in all languages.

blcks_problem::texts! {
    NO_HOST = "mail.no_host" ("host"),
        "The name of the mail server is needed.",
        "Der Name des Mailservers wird benötigt.";
    INVALID_HOST = "mail.invalid_host" ("host"),
        "The name of the mail server must be a host name.",
        "Der Name des Mailservers muss ein Hostname sein.";
    INVALID_PORT = "mail.invalid_port" ("port"),
        "The port must be a number from 1 to 65535.",
        "Der Port muss eine Zahl von 1 bis 65535 sein.";
    ENCRYPTION_NEEDED = "mail.encryption_needed" ("encryption"),
        "Only a mail server on the same machine can be used without encryption.",
        "Ohne Verschlüsselung kann nur ein Mailserver auf derselben Maschine verwendet werden.";
    NO_USERNAME = "mail.no_username" ("username"),
        "The password needs a user name.",
        "Das Passwort braucht einen Benutzernamen.";
    NO_PASSWORD = "mail.no_password" ("password"),
        "The user name needs a password.",
        "Der Benutzername braucht ein Passwort.";
    INVALID_SENDER = "mail.invalid_sender" ("from"),
        "The sender must be an email address.",
        "Der Absender muss eine E-Mail-Adresse sein.";
}

#[cfg(test)]
mod tests {
    #[test]
    fn api_3_the_texts_are_complete() {
        blcks_problem::check_texts(super::ALL, &["mail"]);
    }
}
