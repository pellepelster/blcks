//! What each command does.

use std::io::{self, IsTerminal};
use std::time::Instant;

use reqwest::Method;
use serde::de::DeserializeOwned;
use serde_json::{Map, Value, json};
use tokio::time::sleep;

use crate::client::{Client, encode, message_of};
use crate::constants::{
    ACME, CERTIFICATE_PAUSE, CERTIFICATE_TIMEOUT, CONFIGURATIONS_PATH, HEALTH_PATH, KEYS_PATH,
    SESSION_PATH, STATUS_PATH, USERS_PATH,
};
use crate::error::Error;
use crate::input::{ask, confirm, read_all};
use crate::model::{
    AcmeDetails, ClusterHealth, ClusterStatus, Configuration, ModuleHealth, NewUser, NewValues,
    Session, Setting, SettingType, User, Values,
};
use crate::output::{plain, printable, table, write, write_json};

pub(crate) struct Context {
    pub(crate) client: Client,
    pub(crate) json: bool,
}

impl Context {
    /// As JSON, or as the text.
    fn show<T: DeserializeOwned>(
        &self,
        answer: Value,
        text: impl FnOnce(T) -> String,
    ) -> Result<(), Error> {
        if self.json {
            write_json(&answer)?;
        } else {
            write(&text(parse(answer)?))?;
        }
        Ok(())
    }

    pub(crate) async fn whoami(&self) -> Result<(), Error> {
        let answer = self.client.get(SESSION_PATH).await?;
        self.show(answer, |session: Session| {
            table(["NAME", "ROLE"], &[[session.name, session.role]])
        })
    }

    pub(crate) async fn health(&self) -> Result<(), Error> {
        let answer = self.client.get(HEALTH_PATH).await?;
        let health: ClusterHealth = parse(answer.clone())?;
        self.show(answer, |health: ClusterHealth| health_text(&health))?;
        fail_if_unavailable(&health.status)
    }

    pub(crate) async fn module_health(&self, path: &str) -> Result<(), Error> {
        let answer = self.client.get(&admin_path(path, "health")?).await?;
        let health: ModuleHealth = parse(answer.clone())?;
        self.show(answer, |health: ModuleHealth| module_health_text(&health))?;
        fail_if_unavailable(&health.status)
    }

    pub(crate) async fn status(&self) -> Result<(), Error> {
        let answer = self.client.get(STATUS_PATH).await?;
        self.show(answer, |status: ClusterStatus| {
            let rows: Vec<_> = (status.members.into_iter())
                .map(|member| {
                    let is_leader = status.leader.as_ref() == Some(&member.id);
                    let is_connected = member.connected || member.id == status.id;
                    [
                        member.id,
                        member.address.unwrap_or_default(),
                        yes_or_no(is_leader),
                        yes_or_no(member.voter),
                        yes_or_no(is_connected),
                    ]
                })
                .collect();
            table(["NODE", "ADDRESS", "LEADER", "VOTER", "CONNECTED"], &rows)
        })
    }

    pub(crate) async fn users(&self) -> Result<(), Error> {
        let answer = self.client.get(USERS_PATH).await?;
        self.show(answer, |users: Vec<User>| {
            let rows = users.into_iter();
            let rows = rows.map(|user| [user.email, user.name.unwrap_or_default(), user.added]);
            table(["EMAIL", "NAME", "ADDED"], &rows.collect::<Vec<_>>())
        })
    }

    pub(crate) async fn add_user(&self, email: String, name: String) -> Result<(), Error> {
        let user = NewUser { email, name };
        let sent = self.client.send_json(Method::POST, USERS_PATH, Some(&user));
        self.show(sent.await?, |user: User| {
            format!("added {}\n", printable(&user.email))
        })
    }

    pub(crate) async fn delete_user(&self, email: &str, yes: bool) -> Result<(), Error> {
        let user = self.find_user(email).await?;
        confirm(&format!("Delete the user {}?", printable(&user.email)), yes)?;
        let path = format!("{USERS_PATH}/{}", encode(&user.id)?);
        self.send_empty(Method::DELETE, &path).await?;
        self.tell(&format!("deleted {}", user.email))
    }

    pub(crate) async fn sign_out(&self, email: &str) -> Result<(), Error> {
        let user = self.find_user(email).await?;
        let path = format!("{USERS_PATH}/{}/sign-out", encode(&user.id)?);
        self.send_empty(Method::POST, &path).await?;
        self.tell(&format!("signed out {}", user.email))
    }

    async fn find_user(&self, email: &str) -> Result<User, Error> {
        let users: Vec<User> = parse(self.client.get(USERS_PATH).await?)?;
        let is_same = |user: &User| user.email.to_lowercase() == email.trim().to_lowercase();
        (users.into_iter().find(is_same))
            .ok_or_else(|| Error::input(format!("there is no user {email}")))
    }

    pub(crate) async fn modules(&self) -> Result<(), Error> {
        let answer = self.client.get(CONFIGURATIONS_PATH).await?;
        self.show(answer, |modules: Vec<Configuration>| {
            let mut rows = Vec::new();
            for module in &modules {
                rows.extend(settings_of(module).map(|setting| {
                    let name = setting.name.clone();
                    [
                        command_of(&module.path),
                        name,
                        kind_of(setting),
                        setting.label.clone(),
                    ]
                }));
            }
            table(["MODULE", "NAME", "VALUE", "DESCRIPTION"], &rows)
        })
    }

    pub(crate) async fn configuration(&self, path: &str) -> Result<(), Error> {
        let module = self.find_module(path).await?;
        let answer = self
            .client
            .get(&admin_path(&module.path, "configuration")?)
            .await?;
        self.show(answer, |values: Values| values_text(&values))
    }

    pub(crate) async fn configure(&self, path: &str, changes: &[String]) -> Result<(), Error> {
        let module = self.find_module(path).await?;
        let mut values = Map::new();
        for change in changes {
            let (name, value) = match change.split_once('=') {
                Some((name, value)) => (name, Some(value)),
                None => (change.as_str(), None),
            };
            let setting = settings_of(&module).find(|setting| setting.name == name);
            let setting = setting.ok_or_else(|| unknown_setting(&module, name))?;
            if values.contains_key(name) {
                return Err(Error::input(format!("{name} is there more than once")));
            }
            let is_secret = matches!(setting.setting_type, SettingType::Text { secret: true });
            let value = match value {
                Some(_) if is_secret => {
                    return Err(Error::input(format!(
                        "{name} is secret, and other processes can see parameters: only write `{name}`, then \
                         the value is asked for"
                    )));
                }
                Some(value) => value.to_string(),
                None => ask(&setting.label, is_secret)?,
            };
            values.insert(name.to_string(), value_of(setting, value)?);
        }
        self.save(&module, values).await
    }

    pub(crate) async fn turn(&self, path: &str, on: bool) -> Result<(), Error> {
        let module = self.find_module(path).await?;
        let Some(switch) = &module.enabled else {
            let command = command_of(&module.path);
            return Err(Error::input(format!("the module `{command}` is always on")));
        };
        let values = Map::from_iter([(switch.name.clone(), on.into())]);
        self.save(&module, values).await
    }

    /// Waits until the node has a certificate. It tries again by itself, so a problem only ends the waiting.
    pub(crate) async fn set_up_https(&self, domain: &str, values: Value) -> Result<(), Error> {
        let module = self.find_module(ACME).await?;
        let health_path = admin_path(&module.path, "health")?;
        let Some(switch) = &module.enabled else {
            return Err(Error::input("this node can not turn HTTPS on"));
        };
        let mut values = values.as_object().cloned().unwrap_or_default();
        values.insert(switch.name.clone(), true.into());
        self.change(&module, values).await?;
        eprintln!("waiting for the certificate of {}", printable(domain));
        let start = Instant::now();
        loop {
            sleep(CERTIFICATE_PAUSE).await;
            let answer = self.client.get(&health_path).await?;
            let health: ModuleHealth = parse(answer.clone())?;
            // It has none until the node knows that the module is on.
            if let Ok(details) = parse::<AcmeDetails>(health.details) {
                if let Some(problem) = details.error {
                    return Err(Error::Rejected(problem));
                }
                let is_wanted = details.domain.as_deref() == Some(&domain.to_lowercase());
                if let Some(end) = details.valid_until.filter(|_| is_wanted) {
                    if self.json {
                        return Ok(write_json(&answer)?);
                    }
                    let domain = domain.to_lowercase();
                    return self.tell(&format!("https://{domain} has a certificate until {end}"));
                }
            }
            if start.elapsed() > CERTIFICATE_TIMEOUT {
                let message = "there is no certificate yet, the node still tries to get one";
                return Err(Error::Rejected(message.to_string()));
            }
        }
    }

    async fn save(&self, module: &Configuration, values: Map<String, Value>) -> Result<(), Error> {
        let answer = self.change(module, values).await?;
        self.show(answer, |values: Values| values_text(&values))
    }

    async fn change(
        &self,
        module: &Configuration,
        values: Map<String, Value>,
    ) -> Result<Value, Error> {
        let (path, values) = (
            admin_path(&module.path, "configuration")?,
            NewValues { values },
        );
        let sent = self.client.send_json(Method::PUT, &path, Some(&values));
        let answer = sent.await?;
        let saved: Values = parse(answer.clone())?;
        for warning in &saved.errors {
            eprintln!("warning: {}", printable(&message_of(warning)));
        }
        Ok(answer)
    }

    /// By its path, e.g. `login/email`.
    async fn find_module(&self, path: &str) -> Result<Configuration, Error> {
        let modules: Vec<Configuration> = parse(self.client.get(CONFIGURATIONS_PATH).await?)?;
        let known: Vec<_> = (modules.iter())
            .map(|module| command_of(&module.path))
            .collect();
        (modules.into_iter().find(|module| module.path == path)).ok_or_else(|| {
            let (command, known) = (command_of(path), known.join(", "));
            Error::input(format!(
                "no module `{command}` can be configured, only: {known}"
            ))
        })
    }

    pub(crate) async fn value(&self, key: &str) -> Result<(), Error> {
        let value = self.client.get_text(&key_path(key)?).await?;
        if self.json {
            write_json(&json!(value))?;
        } else {
            // As it is stored, so that scripts can use it. Only a person needs the end of the line.
            write(&value)?;
            if io::stdout().is_terminal() {
                write("\n")?;
            }
        }
        Ok(())
    }

    pub(crate) async fn set_value(&self, key: &str, value: Option<String>) -> Result<(), Error> {
        let path = key_path(key)?;
        let value = value.map_or_else(read_all, Ok)?;
        self.client.put_text(&path, value).await?;
        self.tell(&format!("set {key}"))
    }

    pub(crate) async fn delete_value(&self, key: &str, yes: bool) -> Result<(), Error> {
        let path = key_path(key)?;
        confirm(&format!("Delete the key {}?", printable(key)), yes)?;
        self.send_empty(Method::DELETE, &path).await?;
        self.tell(&format!("deleted {key}"))
    }

    pub(crate) async fn call(
        &self,
        method: Method,
        path: &str,
        content: Option<String>,
    ) -> Result<(), Error> {
        let content = match content.as_deref() {
            Some("-") => Some(read_all()?),
            _ => content,
        };
        let content: Option<Value> = content
            .map(|content| serde_json::from_str(&content))
            .transpose()
            .map_err(|error| Error::input(format!("the content is not JSON: {error}")))?;
        let answer = self.client.call(method, path, content.as_ref()).await?;
        Ok(write_json(&answer)?)
    }

    async fn send_empty(&self, method: Method, path: &str) -> Result<(), Error> {
        let sent = self.client.send_json(method, path, None::<&()>);
        sent.await.map(drop)
    }

    /// Only for people, a script knows it from the exit code.
    fn tell(&self, message: &str) -> Result<(), Error> {
        if !self.json {
            write(&format!("{}\n", printable(message)))?;
        }
        Ok(())
    }
}

fn parse<T: DeserializeOwned>(answer: Value) -> Result<T, Error> {
    serde_json::from_value(answer).map_err(|error| Error::Unexpected(error.to_string()))
}

/// Of a module, e.g. `/v1/login/email/admin/health` (MODULE-5).
fn admin_path(module: &str, name: &str) -> Result<String, Error> {
    let parts: Vec<_> = module.split('/').map(encode).collect::<Result<_, _>>()?;
    Ok(format!("/v1/{}/admin/{name}", parts.join("/")))
}

/// How the commands of a module start (CLI-1).
fn command_of(path: &str) -> String {
    path.replace('/', " ")
}

fn fail_if_unavailable(status: &str) -> Result<(), Error> {
    if status == "unavailable" {
        return Err(Error::Rejected("it is unavailable".to_string()));
    }
    Ok(())
}

fn key_path(key: &str) -> Result<String, Error> {
    Ok(format!("{KEYS_PATH}/{}", encode(key)?))
}

fn yes_or_no(value: bool) -> String {
    if value { "yes" } else { "no" }.to_string()
}

fn health_text(health: &ClusterHealth) -> String {
    let mut rows = Vec::new();
    for node in &health.nodes {
        let error = node.error.clone().unwrap_or_default();
        rows.push([node.id.clone(), String::new(), node.status.clone(), error]);
        for (key, module) in &node.modules {
            let problem = problem_of(module);
            rows.push([node.id.clone(), key.clone(), status_of(module), problem]);
        }
    }
    table(["NODE", "MODULE", "STATUS", "PROBLEM"], &rows)
}

fn module_health_text(module: &ModuleHealth) -> String {
    let mut rows = vec![["status".to_string(), status_of(module)]];
    match &module.details {
        Value::Null => {}
        Value::Object(details) => {
            rows.extend(
                details
                    .iter()
                    .map(|(name, value)| [name.clone(), plain(value)]),
            );
        }
        _ => rows.push(["error".to_string(), problem_of(module)]),
    }
    table(["NAME", "VALUE"], &rows)
}

fn status_of(module: &ModuleHealth) -> String {
    match module.enabled {
        Some(false) => "off".to_string(),
        _ => module.status.clone(),
    }
}

/// Empty if there is none.
fn problem_of(module: &ModuleHealth) -> String {
    match &module.details {
        // Why the module did not tell its health.
        Value::String(reason) => reason.clone(),
        details => match details.get("error") {
            None | Some(Value::Null) => String::new(),
            Some(error) => plain(error),
        },
    }
}

/// The off switch is the first one.
fn settings_of(module: &Configuration) -> impl Iterator<Item = &Setting> {
    module.enabled.iter().chain(&module.settings)
}

fn kind_of(setting: &Setting) -> String {
    match &setting.setting_type {
        SettingType::Switch {} => "true, false".to_string(),
        SettingType::Text { secret: true } => "secret".to_string(),
        SettingType::Text { secret: false } => "text".to_string(),
        SettingType::Choice { choices } => {
            let values: Vec<_> = choices.iter().map(|choice| choice.value.as_str()).collect();
            values.join(", ")
        }
    }
}

/// The node checks everything else, and tells all problems at once (API-5).
fn value_of(setting: &Setting, value: String) -> Result<Value, Error> {
    match setting.setting_type {
        SettingType::Switch {} => (value.parse::<bool>())
            .map(Value::from)
            .map_err(|_| Error::input(format!("{} can only be true or false", setting.name))),
        _ => Ok(value.into()),
    }
}

fn unknown_setting(module: &Configuration, name: &str) -> Error {
    let known: Vec<_> = settings_of(module)
        .map(|setting| setting.name.as_str())
        .collect();
    let (command, known) = (command_of(&module.path), known.join(", "));
    Error::input(format!(
        "the module `{command}` has no `{name}`, only: {known}"
    ))
}

fn values_text(values: &Values) -> String {
    let shown = values
        .values
        .iter()
        .map(|(name, value)| [name.clone(), plain(value)]);
    let secrets = values.secrets.iter().map(|(name, is_set)| {
        let is_set = is_set.as_bool().unwrap_or_default();
        [
            name.clone(),
            if is_set { "(secret)" } else { "" }.to_string(),
        ]
    });
    table(["NAME", "VALUE"], &shown.chain(secrets).collect::<Vec<_>>())
}

#[cfg(test)]
mod tests {
    use super::*;

    fn setting(setting_type: SettingType) -> Setting {
        Setting {
            name: "a".to_string(),
            label: "A".to_string(),
            setting_type,
        }
    }

    #[test]
    fn only_a_switch_is_no_text() {
        let switch = setting(SettingType::Switch {});
        assert_eq!(value_of(&switch, "true".into()).unwrap(), json!(true));
        assert!(value_of(&switch, "on".into()).is_err());
        let text = setting(SettingType::Text { secret: false });
        assert_eq!(value_of(&text, "true".into()).unwrap(), json!("true"));
    }

    #[test]
    fn module_8_shows_which_modules_are_off() {
        let health = json!({ "status": "degraded", "nodes": [
            { "id": "n1", "status": "degraded", "error": null, "modules": {
                "acme": { "status": "healthy", "enabled": false, "details": null },
                "mail": { "status": "degraded", "enabled": true, "details": { "error": "no server" } },
            } },
            { "id": "n2", "status": "unavailable", "error": "no answer", "modules": {} },
        ] });
        let health: ClusterHealth = parse(health).unwrap();
        let expected = "NODE  MODULE  STATUS       PROBLEM\n\
                        n1            degraded\n\
                        n1    acme    off\n\
                        n1    mail    degraded     no server\n\
                        n2            unavailable  no answer\n";
        assert_eq!(health_text(&health), expected);
        let mail = module_health_text(&health.nodes[0].modules["mail"]);
        assert_eq!(mail, "NAME    VALUE\nstatus  degraded\nerror   no server\n");
    }

    #[test]
    fn module_5_cli_1_the_command_is_the_path() {
        assert_eq!(command_of("login/email"), "login email");
        let path = admin_path("login/email", "health").unwrap();
        assert_eq!(path, "/v1/login/email/admin/health");
        assert_eq!(
            admin_path("a?b", "health").unwrap(),
            "/v1/a%3Fb/admin/health"
        );
        assert!(admin_path("a/..", "health").is_err());
    }

    #[test]
    fn module_6_never_shows_a_secret() {
        let values =
            json!({ "values": { "host": "a" }, "secrets": { "password": true, "key": false } });
        let text = values_text(&parse(values).unwrap());
        assert_eq!(
            text,
            "NAME      VALUE\nhost      a\nkey\npassword  (secret)\n"
        );
    }
}
