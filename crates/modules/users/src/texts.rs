//! What is wrong with a user, in all languages. Never contains an address.

blcks_problem::texts! {
    INVALID_ADDRESS = "users.invalid_address" ("email"),
        "The email address is not valid.",
        "Die E-Mail-Adresse ist nicht gültig.";
    INVALID_NAME = "users.invalid_name" ("name"),
        "The name can have at most {} characters, and only a single line.",
        "Der Name darf höchstens {} Zeichen und nur eine Zeile haben.";
    USER_EXISTS = "users.user_exists" ("email"),
        "There already is a user with this email address.",
        "Es gibt schon einen Benutzer mit dieser E-Mail-Adresse.";
    TOO_MANY_USERS = "users.too_many_users",
        "There can be at most {} users.",
        "Es kann höchstens {} Benutzer geben.";
    UNKNOWN_USER = "users.unknown_user",
        "There is no such user.",
        "Diesen Benutzer gibt es nicht.";
}

#[cfg(test)]
mod tests {
    #[test]
    fn api_3_the_texts_are_complete() {
        blcks_problem::check_texts(super::ALL, &["users"]);
    }
}
