//! The errors that endpoints of different modules have, in all languages.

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
    INVALID_OFFSET = "api.invalid_offset" ("offset"),
        "The start of the page must be a number of at least 0.",
        "Der Anfang der Seite muss eine Zahl von mindestens 0 sein.";
    INVALID_LIMIT = "api.invalid_limit" ("limit"),
        "The size of the page must be a number from 1 to {}.",
        "Die Größe der Seite muss eine Zahl von 1 bis {} sein.";
    INVALID_SIZE = "api.invalid_size" ("size"),
        "The size of the photo must be a number of at least 1.",
        "Die Größe des Fotos muss eine Zahl von mindestens 1 sein.";
}

#[cfg(test)]
mod tests {
    #[test]
    fn api_3_the_texts_are_complete() {
        blcks_problem::check_texts(super::ALL, &["api"]);
    }
}
