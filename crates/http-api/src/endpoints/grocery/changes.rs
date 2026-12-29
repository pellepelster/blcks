//! Tells a client which lists change, as long as it is connected (LIST-3).

use std::convert::Infallible;
use std::sync::Arc;
use std::time::Duration;

use aide::openapi::MediaType;
use axum::body::Body;
use axum::extract::State;
use axum::http::{HeaderMap, Method, header};
use axum::response::IntoResponse;
use blcks_module::is_enabled;
use blcks_module_grocery::{GroceryModule, ListChanges};
use futures_util::stream;
use tokio::time::{Instant, sleep};

use super::{Caller, GroceryEndpoint, READ};
use crate::ApiState;
use crate::gate::{Endpoint, token_of};
use crate::openapi::text;

/// How long a client still gets changes after its session ended, or the module was turned off.
const CHECK_INTERVAL: Duration = Duration::from_millis(if cfg!(test) { 20 } else { 5_000 });
/// Connections without any data are closed by others, e.g. proxies.
const KEEP_ALIVE: Duration = Duration::from_millis(if cfg!(test) { 50 } else { 25_000 });

const LISTENING: &str = ": listening\n\n";

pub(super) fn endpoint(module: &Arc<GroceryModule>) -> GroceryEndpoint {
    let module = module.clone();
    let handler =
        async move |State(api): State<Arc<ApiState>>, caller: Caller, headers: HeaderMap| {
            let changes = Changes {
                changes: module.changes(&caller.user),
                token: token_of(&headers).unwrap_or_default().to_vec(),
                user: caller.user,
                module,
                api,
                last_sent: None,
            };
            let events = stream::unfold(changes, async |mut changes| {
                let event = changes.next().await?;
                Some((Ok::<_, Infallible>(event), changes))
            });
            let headers = [
                (header::CONTENT_TYPE, "text/event-stream"),
                (header::CACHE_CONTROL, "no-cache"),
            ];
            (headers, Body::from_stream(events)).into_response()
        };
    Endpoint::new(Method::GET, "/changes", READ, handler, |operation| {
        let description = "Server-sent events. The event `changed` has the ID of a list that the user sees \
                           and that was changed, also if it was deleted or is not shared anymore, e.g. \
                           `{\"listId\":2}`. The response ends with the session, when the module is turned off, \
                           or if changes were missed. The client then has to load its lists again.";
        let summary = "Tells which lists change from now on";
        let mut operation = text::<200>(operation.summary(summary), description);
        let responses = operation.inner_mut().responses.iter_mut();
        let responses = responses.flat_map(|responses| responses.responses.values_mut());
        for response in responses.filter_map(|response| response.as_item_mut()) {
            let events = ("text/event-stream".to_string(), MediaType::default());
            response.content = [events].into();
        }
        operation
    })
}

struct Changes {
    changes: ListChanges,
    module: Arc<GroceryModule>,
    api: Arc<ApiState>,
    user: String,
    token: Vec<u8>,
    /// `None` before anything was sent.
    last_sent: Option<Instant>,
}

impl Changes {
    /// What is sent next, `None` at the end.
    async fn next(&mut self) -> Option<String> {
        let Some(last_sent) = self.last_sent else {
            // At once, so that the client knows that it does not miss anything from now on.
            return self.send(LISTENING.to_string());
        };
        loop {
            let changed = tokio::select! {
                list = self.changes.next() => Some(list?),
                () = sleep(CHECK_INTERVAL) => None,
            };
            if !self.is_allowed().await {
                return None;
            }
            if let Some(list) = changed {
                return self.send(format!("event: changed\ndata: {{\"listId\":{list}}}\n\n"));
            }
            if last_sent.elapsed() >= KEEP_ALIVE {
                return self.send(": keep-alive\n\n".to_string());
            }
        }
    }

    fn send(&mut self, text: String) -> Option<String> {
        self.last_sent = Some(Instant::now());
        Some(text)
    }

    /// The request was checked when it began, but both can change since then.
    async fn is_allowed(&self) -> bool {
        // MODULE-8
        if !matches!(is_enabled(&*self.module).await, Ok(Some(true))) {
            return false;
        }
        let principal = self.api.authenticator.authenticate(&self.token).await;
        principal.is_ok_and(|principal| principal.name == self.user && principal.role.allows(READ))
    }
}
