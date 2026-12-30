//! What is wrong with the configuration, in all languages.

blcks_problem::texts! {
    NO_KEY = "openrouter.no_api_key" ("api-key"),
        "An API key is needed to use OpenRouter.",
        "Für OpenRouter wird ein API-Schlüssel benötigt.";
    KEY_REFUSED = "openrouter.api_key_refused" ("api-key"),
        "OpenRouter does not accept the API key.",
        "OpenRouter akzeptiert den API-Schlüssel nicht.";
    KEY_NOT_CHECKED = "openrouter.api_key_not_checked" ("api-key"),
        "OpenRouter could not check the API key, please try again later.",
        "OpenRouter konnte den API-Schlüssel nicht prüfen, bitte versuche es später erneut.";
}

#[cfg(test)]
mod tests {
    #[test]
    fn api_3_the_texts_are_complete() {
        blcks_problem::check_texts(super::ALL, &["openrouter"]);
    }
}
