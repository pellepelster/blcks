//! What is wrong with a value, in all languages. The first value is the label of the setting.

blcks_problem::texts! {
    UNKNOWN_SETTING = "api.unknown_setting",
        "There is a value for an unknown setting.",
        "Es gibt einen Wert für eine unbekannte Einstellung.";
    NOT_A_SWITCH = "api.setting_not_a_switch",
        "The setting \"{}\" must be true or false.",
        "Die Einstellung „{}“ muss true oder false sein.";
    NOT_A_TEXT = "api.setting_not_a_text",
        "The setting \"{}\" must be a text.",
        "Die Einstellung „{}“ muss ein Text sein.";
    TOO_LONG = "api.setting_too_long",
        "The setting \"{}\" can have at most {} characters.",
        "Die Einstellung „{}“ darf höchstens {} Zeichen haben.";
    NOT_A_LINE = "api.setting_not_a_line",
        "The setting \"{}\" must be a single line without control characters.",
        "Die Einstellung „{}“ muss eine einzelne Zeile ohne Steuerzeichen sein.";
    NOT_A_CHOICE = "api.setting_not_a_choice",
        "The setting \"{}\" must be one of the choices.",
        "Die Einstellung „{}“ muss eine der Auswahlmöglichkeiten sein.";
}

#[cfg(test)]
mod tests {
    #[test]
    fn api_3_the_texts_are_complete() {
        blcks_problem::check_texts(super::ALL, &["api"]);
    }
}
