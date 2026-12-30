//! The errors of the endpoints that belong to no module, or that all modules have, in all languages.

blcks_problem::texts! {
    MODULE_OFF = "api.module_off",
        "An administrator has turned this off.",
        "Ein Administrator hat das ausgeschaltet.";
    LOGIN_REJECTED = "api.login_rejected",
        "The login was not accepted.",
        "Die Anmeldung wurde nicht akzeptiert.";
    APP_CODE_REJECTED = "api.app_code_rejected" ("code"),
        "The code is wrong, has expired or was already used.",
        "Der Code ist falsch, abgelaufen oder wurde schon verwendet.";
    TOO_MANY_LOGINS = "api.too_many_logins",
        "Too many logins failed, please try again later.",
        "Zu viele Anmeldungen sind fehlgeschlagen, bitte versuche es später erneut.";
    NO_APP_SESSION = "api.no_app_session",
        "You cannot connect an app with this login.",
        "Mit dieser Anmeldung kannst du keine App verbinden.";
    SHARED_TOKEN = "api.shared_token",
        "Several people can use this login, so it has no settings of its own.",
        "Mehrere Personen können diese Anmeldung verwenden, daher hat sie keine eigenen Einstellungen.";
    PARTLY_SAVED = "module-settings.partly_saved",
        "Not all changes were confirmed, a part of them is possibly saved.",
        "Nicht alle Änderungen wurden bestätigt, ein Teil davon ist möglicherweise gespeichert.";
}

#[cfg(test)]
mod tests {
    #[test]
    fn api_3_the_texts_are_complete() {
        blcks_problem::check_texts(super::ALL, &["api", "module-settings"]);
    }
}
