//! What is wrong with a request, as all modules describe it for the API (API-2), in the languages of the users.

use std::borrow::Cow;

/// The languages that users can choose.
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq)]
pub enum Language {
    #[default]
    English,
    German,
}

impl Language {
    /// The most preferred one of the header `Accept-Language` that is known, or else English (API-4).
    pub fn of(accept_language: &str) -> Self {
        let mut best = (Self::default(), 0.0);
        for range in accept_language.split(',') {
            let mut parts = range.split(';');
            let tag = parts.next().unwrap_or_default().trim();
            let language = match tag.split('-').next() {
                Some(tag) if tag.eq_ignore_ascii_case("en") => Self::English,
                Some(tag) if tag.eq_ignore_ascii_case("de") => Self::German,
                _ => continue,
            };
            let weight = parts.find_map(|part| part.trim().strip_prefix("q="));
            let weight = weight.map_or(Ok(1.0), str::parse);
            // The first one of those with the same weight is preferred.
            if let Ok(weight) = weight
                && weight > best.1
            {
                best = (language, weight);
            }
        }
        best.0
    }
}

/// A message, in all languages. Each `{}` is replaced by a value of the problem.
#[derive(Debug, PartialEq, Eq)]
pub struct Text {
    /// Never changes, because clients can use it (API-3).
    pub code: &'static str,
    /// The value of the request that it is about, if this is always the same one.
    field: Option<&'static str>,
    english: &'static str,
    german: &'static str,
}

impl Text {
    pub const fn new(code: &'static str, english: &'static str, german: &'static str) -> Self {
        Self {
            code,
            field: None,
            english,
            german,
        }
    }

    pub const fn of_field(mut self, field: &'static str) -> Self {
        self.field = Some(field);
        self
    }

    /// Without the values.
    pub fn in_language(&self, language: Language) -> &'static str {
        match language {
            Language::English => self.english,
            Language::German => self.german,
        }
    }
}

/// Defines texts: `NAME = "code" ("field"), "English", "German";`, where the field is optional. The tests of the
/// crate can check `ALL` of them with `check_texts`.
#[macro_export]
macro_rules! texts {
    ($($name:ident = $code:literal $(($field:literal))?, $english:literal, $german:literal;)*) => {
        $(#[allow(unreachable_pub)]
        pub static $name: $crate::Text =
            $crate::Text::new($code, $english, $german)$(.of_field($field))?;)*

        #[cfg(test)]
        pub(crate) static ALL: &[&$crate::Text] = &[$(&$name),*];
    };
}

/// For tests. Panics if a text is incomplete, or if its code does not start with one of the prefixes (API-3).
pub fn check_texts(texts: &[&Text], prefixes: &[&str]) {
    for (index, text) in texts.iter().enumerate() {
        let Text { code, .. } = text;
        let (prefix, name) = code.split_once('.').unwrap_or_default();
        assert!(prefixes.contains(&prefix) && !name.is_empty(), "{code}");
        assert!(
            !texts[..index].iter().any(|other| other.code == *code),
            "{code}"
        );
        assert!(!text.english.is_empty() && !text.german.is_empty());
        assert_ne!(text.english, text.german);
        let values = |text: &str| text.matches("{}").count();
        assert_eq!(values(text.english), values(text.german), "{code}");
    }
}

/// Only an error rejects a request (API-6).
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Severity {
    Error,
    Warning,
}

/// Which status an error has (API-8).
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Kind {
    /// A value is not valid.
    Invalid,
    /// The value is valid, but does not fit to the current state.
    Conflict,
    /// An external service that is needed for the check failed.
    External,
}

/// One thing that is wrong. Never contains a secret (API-7).
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct Problem {
    text: &'static Text,
    severity: Severity,
    kind: Kind,
    field: Option<Cow<'static, str>>,
    /// Replace each `{}` of the text, in this order.
    values: Vec<String>,
    needs: Option<&'static str>,
}

/// An error.
impl From<&'static Text> for Problem {
    fn from(text: &'static Text) -> Self {
        Self {
            text,
            severity: Severity::Error,
            kind: Kind::Invalid,
            field: text.field.map(Cow::Borrowed),
            values: Vec::new(),
            needs: None,
        }
    }
}

impl Problem {
    pub fn warning(text: &'static Text) -> Self {
        Self {
            severity: Severity::Warning,
            ..text.into()
        }
    }

    /// Replaces the next `{}` of the text.
    pub fn with(mut self, value: impl ToString) -> Self {
        self.values.push(value.to_string());
        self
    }

    pub fn of_field(mut self, field: impl Into<Cow<'static, str>>) -> Self {
        self.field = Some(field.into());
        self
    }

    pub fn of_kind(mut self, kind: Kind) -> Self {
        self.kind = kind;
        self
    }

    /// It is only a problem if this other field is valid (API-5).
    pub fn needs(mut self, field: &'static str) -> Self {
        self.needs = Some(field);
        self
    }

    pub fn code(&self) -> &'static str {
        self.text.code
    }

    pub fn severity(&self) -> Severity {
        self.severity
    }

    pub fn kind(&self) -> Kind {
        self.kind
    }

    pub fn field(&self) -> Option<&str> {
        self.field.as_deref()
    }

    /// Whether it can be wrong because this field is not valid.
    pub fn depends_on(&self, field: &str) -> bool {
        self.field() == Some(field) || self.needs == Some(field)
    }

    pub fn message(&self, language: Language) -> String {
        let mut parts = self.text.in_language(language).split("{}");
        let mut message = parts.next().unwrap_or_default().to_string();
        let mut values = self.values.iter();
        for part in parts {
            message.extend(values.next().map(String::as_str));
            message.push_str(part);
        }
        message
    }
}

/// For what only administrators read, which is always in English.
pub fn in_english(problems: &[Problem]) -> String {
    let messages = problems
        .iter()
        .map(|problem| problem.message(Language::English));
    messages.collect::<Vec<_>>().join(" ")
}

#[cfg(test)]
mod tests {
    use super::*;

    texts! {
        TOO_LONG = "test.too_long" ("name"),
            "\"{}\" can have at most {} characters.",
            "„{}“ darf höchstens {} Zeichen haben.";
        WRONG = "test.wrong", "It is wrong.", "Es ist falsch.";
    }

    #[test]
    fn api_4_finds_the_preferred_language() {
        use Language::{English, German};
        for (header, expected) in [
            ("", English),
            ("de", German),
            ("DE-ch", German),
            ("fr, de;q=0.5", German),
            ("en, de", English),
            ("de, en", German),
            ("de;q=0.4, en;q=0.6", English),
            ("en;q=0.4,de; q=0.6", German),
            // 0 means that it is not wanted.
            ("de;q=0", English),
            ("de;q=x", English),
            ("den, *", English),
        ] {
            assert_eq!(Language::of(header), expected, "{header}");
        }
    }

    #[test]
    fn api_2_a_problem_has_a_message_with_its_values() {
        check_texts(ALL, &["test"]);
        // A value is never replaced itself.
        let problem = Problem::from(&TOO_LONG).with("{}").with(5);
        let message = problem.message(Language::English);
        assert_eq!(message, "\"{}\" can have at most 5 characters.");
        let message = problem.message(Language::German);
        assert_eq!(message, "„{}“ darf höchstens 5 Zeichen haben.");
        assert_eq!(problem.field(), Some("name"));
        assert_eq!(problem.severity(), Severity::Error);

        let problem = Problem::warning(&WRONG).needs("other");
        assert_eq!((problem.code(), problem.field()), ("test.wrong", None));
        assert_eq!(problem.severity(), Severity::Warning);
        assert!(problem.depends_on("other") && !problem.depends_on("name"));
        assert_eq!(problem.of_field("a").field(), Some("a"));
    }
}
