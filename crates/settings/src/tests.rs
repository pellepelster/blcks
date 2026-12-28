use serde_json::{Value, json};

use super::*;

const fn text(default: &'static str, secret: bool) -> SettingType {
    SettingType::Text {
        default,
        max_length: 5,
        secret,
    }
}

const fn choice(default: &'static str) -> SettingType {
    const CHOICES: &[Choice] = &[
        Choice {
            value: "a",
            label: "A",
        },
        Choice {
            value: "b",
            label: "B",
        },
    ];
    SettingType::Choice {
        default,
        choices: CHOICES,
    }
}

const fn setting(name: &'static str, setting_type: SettingType) -> Setting {
    Setting::new(name, "Label", "Description", setting_type)
}

static ON: Setting = setting("on", SettingType::Switch { default: false });
static NAME: Setting = setting("name", text("ab", false));
static KEY: Setting = setting("key", text("", true));
static CHOICE: Setting = setting("choice", choice("a"));
static SETTINGS: ModuleSettings = ModuleSettings {
    description: "",
    switch: Some(&ON),
    settings: &[&ON, &NAME, &KEY, &CHOICE],
};

fn values(stored: Value) -> SettingValues {
    SettingValues::from_stored(&SETTINGS, Some(&stored.to_string())).unwrap()
}

fn change(values: &SettingValues, changes: Value) -> Result<SettingValues, Vec<String>> {
    values.changed(changes.as_object().unwrap())
}

#[test]
fn module_12_values_can_be_changed() {
    let values = SettingValues::from_stored(&SETTINGS, None).unwrap();
    assert!(!values.is_on());
    assert_eq!(values.text(&NAME), "ab");
    assert_eq!(values.text(&CHOICE), "a");
    let changes = json!({ "on": true, "name": " äöüßé ", "key": "k", "choice": "b" });
    let changed = change(&values, changes).unwrap();
    assert!(changed.is_on());
    assert_eq!(changed.text(&NAME), "äöüßé");
    assert_eq!(changed.text(&KEY), "k");
    assert_eq!(changed.text(&CHOICE), "b");
    // Everything else stays the same, and the default is not stored.
    let changed = change(&changed, json!({ "on": false, "key": "" })).unwrap();
    let expected = json!({ "name": "äöüßé", "choice": "b" });
    assert_eq!(changed.to_stored(), expected.to_string());
    let again = SettingValues::from_stored(&SETTINGS, Some(&changed.to_stored())).unwrap();
    assert_eq!(again.text(&NAME), "äöüßé");
}

#[test]
fn module_12_tells_all_problems_without_the_values() {
    let values = values(json!({}));
    let changes = json!({
        "on": "secret",
        "name": 5,
        "key": "secret",
        "choice": "secret",
        "secret": "secret",
    });
    let problems = change(&values, changes).unwrap_err();
    assert_eq!(problems.len(), 5);
    assert!(!problems.join("").contains("secret"), "{problems:?}");
    assert!(change(&values, json!({ "name": "a\nb" })).is_err());
    // Nothing is changed if only one is wrong.
    assert!(change(&values, json!({ "on": true, "name": "123456" })).is_err());
}

#[test]
fn module_12_secrets_are_not_shown() {
    let values = values(json!({ "key": "k123" }));
    assert_eq!(
        values.secrets(),
        *json!({ "key": true }).as_object().unwrap()
    );
    let public = json!({ "on": false, "name": "ab", "choice": "a" });
    assert_eq!(values.public(), *public.as_object().unwrap());
    assert!(!format!("{values:?}").contains("k123"));
    let empty = change(&values, json!({ "key": "" })).unwrap();
    assert_eq!(empty.secrets()["key"], false);
    let damaged = SettingValues::from_stored(&SETTINGS, Some("k123"));
    assert!(!damaged.unwrap_err().to_string().contains("k123"));
}

#[test]
fn values_of_other_versions_are_kept_but_not_used() {
    let stored = json!({ "new": 1, "name": "too long", "choice": "c" });
    let values = values(stored);
    assert_eq!(values.text(&NAME), "ab");
    assert_eq!(values.text(&CHOICE), "a");
    assert!(!values.public().contains_key("new"));
    let changed = change(&values, json!({ "on": true })).unwrap();
    let expected = json!({ "new": 1, "name": "too long", "choice": "c", "on": true });
    let stored: Value = serde_json::from_str(&changed.to_stored()).unwrap();
    assert_eq!(stored, expected);
}

#[test]
fn module_12_rejects_wrong_descriptions() {
    SETTINGS.check().unwrap();
    static LONG: Setting = setting("a", text("123456", false));
    static UNKNOWN: Setting = setting("a", choice("c"));
    static SECRET: Setting = setting("a", text("a", true));
    static WRONG: [(&str, &[&Setting], Option<&Setting>); 6] = [
        ("more than one", &[&NAME, &KEY, &NAME], None),
        ("default", &[&LONG], None),
        ("default", &[&UNKNOWN], None),
        ("secret", &[&SECRET], None),
        ("not a switch", &[&NAME], Some(&NAME)),
        ("not a switch", &[&NAME], Some(&ON)),
    ];
    for (message, settings, switch) in &WRONG {
        let description = ModuleSettings {
            description: "",
            switch: *switch,
            settings,
        };
        let error = description.check().unwrap_err().to_string();
        assert!(error.contains(message), "{error}");
    }
    let name = |name| std::panic::catch_unwind(|| setting(name, choice("a"))).is_err();
    assert!(name("api_key") && name("") && !name("api-key"));
}
