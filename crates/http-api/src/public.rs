//! Offers the API and the web apps to the network, only encrypted. The port without encryption only proves who
//! the domain belongs to, and leads browsers to the other one.

mod connection;

use std::convert::Infallible;
use std::io;
use std::net::{Ipv4Addr, SocketAddr};
use std::pin::Pin;
use std::sync::Arc;
use std::time::Duration;

use axum::Router;
use axum::body::Body;
use axum::extract::ConnectInfo;
use axum::http::{HeaderValue, Method, StatusCode, header};
use axum::http::{Request, Uri};
use axum::response::{IntoResponse, Redirect, Response};
use blcks_base::ConnectionLimit;
use blcks_module_acme::{AcmeModule, Offer};
use rustls::ServerConfig;
use rustls::crypto::ring;
use rustls::server::{ClientHello, ResolvesServerCert};
use rustls::sign::CertifiedKey;
use tokio::net::{TcpListener, TcpStream};
use tokio::sync::watch;
use tokio::task::JoinSet;
use tokio::time::{sleep, timeout};
use tokio_rustls::TlsAcceptor;
use tower::ServiceExt;

/// So that enough files are left for everything else.
const MAX_HTTPS: usize = 512;
/// Several users can be behind the same router, and each browser opens some connections.
const MAX_HTTPS_PER_CLIENT: usize = 64;
const MAX_HTTP: usize = 128;
const MAX_HTTP_PER_CLIENT: usize = 16;
const TLS_TIMEOUT: Duration = Duration::from_secs(10);
/// How long to wait before a port that is not free is tried again.
const RETRY: Duration = Duration::from_secs(if cfg!(test) { 1 } else { 10 });
/// Tells browsers to only use HTTPS for the next 180 days.
const ONLY_HTTPS: HeaderValue = HeaderValue::from_static("max-age=15552000");
const PROOFS: &str = "/.well-known/acme-challenge/";
const HTTPS_PORT: u16 = 443;

type Work<'a> = Pin<Box<dyn Future<Output = ()> + Send + 'a>>;

/// The ports that are open while the module for HTTPS is turned on.
pub struct PublicPorts {
    pub acme: Arc<AcmeModule>,
    pub http: SocketAddr,
    pub https: SocketAddr,
}

impl PublicPorts {
    /// Never ends.
    pub(crate) async fn serve(self, router: Router) {
        let config = tls_config(self.acme.offer());
        tokio::join!(self.serve_http(), self.serve_https(router, config));
    }

    async fn serve_http(&self) {
        let limit = ConnectionLimit::new(MAX_HTTP, MAX_HTTP_PER_CLIENT);
        let is_wanted = |offer: &Offer| offer.domain.is_some();
        self.keep_open(self.http, is_wanted, |listener| {
            let work = accept(listener, &limit, move |stream, _| {
                let (acme, port) = (self.acme.clone(), self.https.port());
                connection::serve(stream, move |request| {
                    let acme = acme.clone();
                    async move { Ok::<_, Infallible>(answer(&acme, port, request).await) }
                })
            });
            Box::pin(work)
        })
        .await;
    }

    async fn serve_https(&self, router: Router, config: Arc<ServerConfig>) {
        let limit = ConnectionLimit::new(MAX_HTTPS, MAX_HTTPS_PER_CLIENT);
        let acceptor = TlsAcceptor::from(config);
        let (acceptor, router) = (&acceptor, &router);
        let is_wanted = |offer: &Offer| offer.certificate.is_some();
        self.keep_open(self.https, is_wanted, |listener| {
            let work = accept(listener, &limit, move |stream, address| {
                let (acceptor, router) = (acceptor.clone(), router.clone());
                let offer = self.acme.offer();
                async move {
                    // Errors are not printed, because everybody can cause very many of them.
                    let Ok(Ok(stream)) = timeout(TLS_TIMEOUT, acceptor.accept(stream)).await else {
                        return;
                    };
                    connection::serve(stream, move |mut request| {
                        request.extensions_mut().insert(ConnectInfo(address));
                        let (router, is_trusted) = (router.clone(), offer.borrow().is_trusted);
                        async move {
                            let mut response = router.oneshot(request).await?;
                            if is_trusted {
                                let headers = response.headers_mut();
                                headers.insert(header::STRICT_TRANSPORT_SECURITY, ONLY_HTTPS);
                            }
                            Ok::<_, Infallible>(response)
                        }
                    })
                    .await;
                }
            });
            Box::pin(work)
        })
        .await;
    }

    /// Opens the port whenever it is wanted. Otherwise the port and all of its connections are closed.
    async fn keep_open<'a>(
        &self,
        address: SocketAddr,
        is_wanted: impl Fn(&Offer) -> bool,
        serve: impl Fn(TcpListener) -> Work<'a>,
    ) {
        let mut offer = self.acme.offer();
        loop {
            if offer.wait_for(&is_wanted).await.is_err() {
                return;
            }
            let work = async {
                loop {
                    match bind(address).await {
                        Ok(listener) => {
                            self.acme.report_port(address.port(), None);
                            println!("listening on {address} for everybody");
                            serve(listener).await;
                        }
                        Err(error) => {
                            let port = address.port();
                            let problem = format!("The port {port} can not be used: {error}.");
                            self.acme.report_port(port, Some(problem));
                            sleep(RETRY).await;
                        }
                    }
                }
            };
            tokio::select! {
                () = work => {}
                _ = offer.wait_for(|offer| !is_wanted(offer)) => {}
            }
            self.acme.report_port(address.port(), None);
        }
    }
}

/// All addresses of this computer are also the ones for IPv4 if it does not have IPv6.
async fn bind(address: SocketAddr) -> io::Result<TcpListener> {
    let result = TcpListener::bind(address).await;
    match result {
        Err(error)
            if address.is_ipv6()
                && address.ip().is_unspecified()
                && error.kind() != io::ErrorKind::AddrInUse
                && error.kind() != io::ErrorKind::PermissionDenied =>
        {
            TcpListener::bind((Ipv4Addr::UNSPECIFIED, address.port())).await
        }
        result => result,
    }
}

/// Never ends. All connections are closed when it is cancelled.
async fn accept<F: Future<Output = ()> + Send + 'static>(
    listener: TcpListener,
    limit: &ConnectionLimit,
    serve: impl Fn(TcpStream, SocketAddr) -> F,
) {
    let mut connections = JoinSet::new();
    loop {
        let slot = limit.slot().await;
        let accepted = tokio::select! {
            accepted = listener.accept() => accepted,
            // Only so that they do not pile up.
            Some(_) = connections.join_next() => continue,
        };
        match accepted {
            Ok((stream, address)) => {
                let Some(counted) = slot.begin(address.ip()) else {
                    continue;
                };
                let work = serve(stream, address);
                connections.spawn(async move {
                    work.await;
                    drop(counted);
                });
            }
            Err(error) => {
                eprintln!("could not accept a connection: {error}");
                sleep(Duration::from_secs(1)).await;
            }
        }
    }
}

/// What the port without encryption answers.
async fn answer(acme: &AcmeModule, https_port: u16, request: Request<Body>) -> Response {
    let uri = request.uri();
    if let Some(token) = uri.path().strip_prefix(PROOFS) {
        let is_read = matches!(*request.method(), Method::GET | Method::HEAD);
        return match acme.proof(token).await {
            Some(proof) if is_read => {
                ([(header::CONTENT_TYPE, "application/octet-stream")], proof).into_response()
            }
            _ => StatusCode::NOT_FOUND.into_response(),
        };
    }
    let domain = acme.offer().borrow().domain.clone();
    // It was turned off just now.
    let Some(domain) = domain else {
        return StatusCode::SERVICE_UNAVAILABLE.into_response();
    };
    Redirect::temporary(&https_url(&domain, https_port, uri)).into_response()
}

/// Never uses the host of the request, because it can be anything.
fn https_url(domain: &str, port: u16, uri: &Uri) -> String {
    let path = uri.path_and_query().map_or("/", |path| path.as_str());
    let path = if path.starts_with('/') { path } else { "/" };
    if port == HTTPS_PORT {
        format!("https://{domain}{path}")
    } else {
        format!("https://{domain}:{port}{path}")
    }
}

fn tls_config(offer: watch::Receiver<Offer>) -> Arc<ServerConfig> {
    // The same as for all other connections, so that the program contains only one.
    #[allow(deprecated)]
    let provider = Arc::new(ring::default_provider());
    let mut config = ServerConfig::builder_with_provider(provider)
        .with_safe_default_protocol_versions()
        .expect("the provider supports them")
        .with_no_client_auth()
        .with_cert_resolver(Arc::new(CurrentCertificate(offer)));
    config.alpn_protocols = vec![b"http/1.1".to_vec()];
    Arc::new(config)
}

/// So that a renewed certificate is used for the next connection.
#[derive(Debug)]
struct CurrentCertificate(watch::Receiver<Offer>);

impl ResolvesServerCert for CurrentCertificate {
    fn resolve(&self, _: ClientHello<'_>) -> Option<Arc<CertifiedKey>> {
        self.0.borrow().certificate.clone()
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn leads_only_to_the_own_domain() {
        for (uri, port, expected) in [
            ("/apps/?a=b", 443, "https://a.example/apps/?a=b"),
            ("/", 8443, "https://a.example:8443/"),
            ("http://evil.example/x", 443, "https://a.example/x"),
            ("//evil.example/x", 443, "https://a.example//evil.example/x"),
            ("*", 443, "https://a.example/"),
            ("evil.example:80", 443, "https://a.example/"),
        ] {
            let url = https_url("a.example", port, &uri.parse().unwrap());
            assert_eq!(url, expected, "{uri}");
        }
    }

    #[tokio::test]
    async fn closes_too_many_connections_of_a_client() {
        use tokio::io::AsyncReadExt;

        let listener = TcpListener::bind("127.0.0.1:0").await.unwrap();
        let address = listener.local_addr().unwrap();
        let limit = ConnectionLimit::new(4, 2);
        let work = accept(listener, &limit, move |stream, _| async move {
            let _open = stream;
            std::future::pending::<()>().await;
        });
        let check = async {
            let mut streams = Vec::new();
            for _ in 0..3 {
                streams.push(TcpStream::connect(address).await.unwrap());
            }
            // Only the last one was closed.
            assert_eq!(streams[2].read(&mut [0]).await.unwrap(), 0);
            let open = timeout(Duration::from_millis(100), streams[0].read(&mut [0])).await;
            assert!(open.is_err());
        };
        tokio::select! {
            () = work => unreachable!(),
            () = check => {}
        }
    }
}
