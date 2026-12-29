//! Answers the requests of one connection, and closes it if the other side is too slow.

use std::convert::Infallible;
use std::io;
use std::pin::Pin;
use std::task::{Context, Poll, ready};
use std::time::Duration;

use axum::body::{Body, BodyDataStream};
use axum::http::Request;
use axum::response::Response;
use futures_util::{StreamExt, stream};
use hyper::body::Incoming;
use hyper::server::conn::http1;
use hyper::service::service_fn;
use hyper_util::rt::{TokioIo, TokioTimer};
use tokio::io::{AsyncRead, AsyncWrite, ReadBuf};
use tokio::time::{Sleep, sleep, timeout};

/// For the headers of a request, also how long a connection can be open without one.
const HEADER_TIMEOUT: Duration = Duration::from_secs(if cfg!(test) { 1 } else { 30 });
/// How long nothing of the content of a request arrives, or nothing of an answer is taken.
const STALLED: Duration = Duration::from_secs(if cfg!(test) { 1 } else { 30 });

pub(super) async fn serve<F>(
    stream: impl AsyncRead + AsyncWrite + Unpin,
    answer: impl Fn(Request<Body>) -> F,
) where
    F: Future<Output = Result<Response, Infallible>>,
{
    let service = service_fn(|request: Request<Incoming>| answer(request.map(limited)));
    // Fails e.g. if the client closes the connection, which is not of interest.
    let _ = http1::Builder::new()
        .timer(TokioTimer::new())
        .header_read_timeout(HEADER_TIMEOUT)
        .serve_connection(TokioIo::new(Impatient::new(stream)), service)
        .await;
}

/// The content fails if nothing more arrives.
fn limited(content: Incoming) -> Body {
    let content = Body::new(content);
    // Keeps that it is empty, or how long it is.
    if hyper::body::Body::is_end_stream(&content) {
        return content;
    }
    let next = |mut content: BodyDataStream| async move {
        match timeout(STALLED, content.next()).await {
            Ok(next) => next.map(|part| (part.map_err(io::Error::other), content)),
            Err(_) => Some((Err(io::ErrorKind::TimedOut.into()), content)),
        }
    };
    Body::from_stream(stream::unfold(content.into_data_stream(), next))
}

/// Fails if the other side does not take what is written.
struct Impatient<S> {
    stream: S,
    /// `None` if the last write did not have to wait.
    deadline: Option<Pin<Box<Sleep>>>,
}

impl<S> Impatient<S> {
    fn new(stream: S) -> Self {
        Self {
            stream,
            deadline: None,
        }
    }
}

impl<S: Unpin> Impatient<S> {
    fn check<T>(
        &mut self,
        context: &mut Context<'_>,
        result: Poll<io::Result<T>>,
    ) -> Poll<io::Result<T>> {
        if result.is_ready() {
            self.deadline = None;
            return result;
        }
        let new = || Box::pin(sleep(STALLED));
        let deadline = self.deadline.get_or_insert_with(new);
        ready!(deadline.as_mut().poll(context));
        Poll::Ready(Err(io::ErrorKind::TimedOut.into()))
    }
}

impl<S: AsyncRead + Unpin> AsyncRead for Impatient<S> {
    fn poll_read(
        mut self: Pin<&mut Self>,
        context: &mut Context<'_>,
        buffer: &mut ReadBuf<'_>,
    ) -> Poll<io::Result<()>> {
        Pin::new(&mut self.stream).poll_read(context, buffer)
    }
}

impl<S: AsyncWrite + Unpin> AsyncWrite for Impatient<S> {
    fn poll_write(
        mut self: Pin<&mut Self>,
        context: &mut Context<'_>,
        data: &[u8],
    ) -> Poll<io::Result<usize>> {
        let result = Pin::new(&mut self.stream).poll_write(context, data);
        self.check(context, result)
    }

    fn poll_flush(mut self: Pin<&mut Self>, context: &mut Context<'_>) -> Poll<io::Result<()>> {
        let result = Pin::new(&mut self.stream).poll_flush(context);
        self.check(context, result)
    }

    fn poll_shutdown(mut self: Pin<&mut Self>, context: &mut Context<'_>) -> Poll<io::Result<()>> {
        let result = Pin::new(&mut self.stream).poll_shutdown(context);
        self.check(context, result)
    }
}

#[cfg(test)]
mod tests {
    use axum::body::to_bytes;
    use axum::response::IntoResponse;
    use tokio::io::{AsyncReadExt, AsyncWriteExt, duplex};

    use tokio::time::Instant;

    use super::*;

    /// Returns what the server answers until it closes the connection.
    async fn exchange(sent: &str) -> String {
        let (mut client, server) = duplex(1024);
        client.write_all(sent.as_bytes()).await.unwrap();
        let answer = |request: Request<Body>| async {
            Ok(match to_bytes(request.into_body(), 1024).await {
                Ok(content) => content.into_response(),
                Err(_) => "stalled".into_response(),
            })
        };
        let read = async {
            let mut text = String::new();
            client.read_to_string(&mut text).await.unwrap();
            text
        };
        let work = async {
            serve(server, answer).await;
        };
        let both = async { tokio::join!(work, read).1 };
        timeout(Duration::from_secs(10), both).await.unwrap()
    }

    #[tokio::test]
    async fn closes_connections_of_slow_clients() {
        assert_eq!(exchange("").await, "");
        assert!(!exchange("GET / HTTP/1.1\r\nHost:").await.contains("200"));
        let request = "POST / HTTP/1.1\r\nHost: a\r\nContent-Length: 5\r\n\r\n";
        assert!(
            exchange(&format!("{request}hello"))
                .await
                .ends_with("hello")
        );
        assert!(
            exchange(&format!("{request}hel"))
                .await
                .ends_with("stalled")
        );
    }

    #[tokio::test]
    async fn closes_connections_of_clients_that_do_not_read() {
        let (mut client, server) = duplex(16);
        client.write_all(b"GET / HTTP/1").await.unwrap();
        let write = async {
            client.write_all(b".1\r\nHost: a\r\n\r\n").await.unwrap();
        };
        let work = serve(server, |_| async { Ok("a".repeat(1000).into_response()) });
        let both = async { tokio::join!(work, write) };
        let begin = Instant::now();
        timeout(Duration::from_secs(10), both).await.unwrap();
        assert!(begin.elapsed() >= STALLED);
    }
}
