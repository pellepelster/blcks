//! The errors that belong to no module, and those of modules without own texts, in all languages.

blcks_problem::texts! {
    MALFORMED_REQUEST = "api.malformed_request",
        "The request is malformed.",
        "Die Anfrage ist fehlerhaft.";
    TOO_LARGE_REQUEST = "api.too_large_request",
        "The request is too large.",
        "Die Anfrage ist zu groß.";
    UNSUPPORTED_TYPE = "api.unsupported_type",
        "The type of the content is not supported.",
        "Dieser Typ des Inhalts wird nicht unterstützt.";
    UNEXPECTED_ERROR = "api.unexpected_error",
        "Something went wrong, the request could not be answered.",
        "Etwas ist schiefgegangen, die Anfrage konnte nicht beantwortet werden.";
    NOT_FOUND = "api.not_found",
        "This does not exist, or you cannot see it.",
        "Das gibt es nicht, oder du kannst es nicht sehen.";
    METHOD_NOT_ALLOWED = "api.method_not_allowed",
        "This cannot be done here.",
        "Das ist hier nicht möglich.";
    UNAVAILABLE = "api.unavailable",
        "This is not available right now, please try again later.",
        "Das ist gerade nicht verfügbar, bitte versuche es später erneut.";
    UNAUTHORIZED = "api.unauthorized",
        "You are not logged in, or your session has ended.",
        "Du bist nicht angemeldet, oder deine Sitzung ist beendet.";
    FORBIDDEN = "api.forbidden",
        "You are not allowed to do this.",
        "Das darfst du nicht.";
    TOO_MANY_REQUESTS = "api.too_many_requests",
        "There were too many requests, please try again later.",
        "Es gab zu viele Anfragen, bitte versuche es später erneut.";
    MODULE_OFF = "api.module_off",
        "An administrator has turned this off.",
        "Ein Administrator hat das ausgeschaltet.";
    INVALID_OFFSET = "api.invalid_offset" ("offset"),
        "The start of the page must be a number of at least 0.",
        "Der Anfang der Seite muss eine Zahl von mindestens 0 sein.";
    INVALID_LIMIT = "api.invalid_limit" ("limit"),
        "The size of the page must be a number from 1 to {}.",
        "Die Größe der Seite muss eine Zahl von 1 bis {} sein.";
    INVALID_SIZE = "api.invalid_size" ("size"),
        "The size of the photo must be a number of at least 1.",
        "Die Größe des Fotos muss eine Zahl von mindestens 1 sein.";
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
    RESERVED_KEY = "cluster.reserved_key" ("key"),
        "The key belongs to the settings, which have their own endpoints.",
        "Der Schlüssel gehört zu den Einstellungen, die eigene Endpunkte haben.";
    NO_LEADER = "cluster.no_leader",
        "Nothing was changed, because the cluster has no reachable leader.",
        "Es wurde nichts geändert, weil der Cluster keinen erreichbaren Leader hat.";
    NOT_CONFIRMED = "cluster.not_confirmed",
        "The change was not confirmed, and can still be applied later.",
        "Die Änderung wurde nicht bestätigt und kann später noch wirksam werden.";
    CHANGED_BY_OTHERS = "cluster.changed_by_others",
        "Nothing was changed, because others changed the same at this moment, please try again.",
        "Es wurde nichts geändert, weil andere gerade dasselbe geändert haben, bitte versuche es erneut.";
    PARTLY_SAVED = "module-settings.partly_saved",
        "Not all changes were confirmed, a part of them is possibly saved.",
        "Nicht alle Änderungen wurden bestätigt, ein Teil davon ist möglicherweise gespeichert.";
}

#[cfg(test)]
mod tests {
    #[test]
    fn api_3_the_texts_are_complete() {
        blcks_problem::check_texts(super::ALL, &["api", "cluster", "module-settings"]);
    }
}
