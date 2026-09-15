// Reports the result of the silent sso check to the console, which loads this page in a hidden
// iframe. A file of its own, not an inline script: the content security policy of the console
// host permits a script from the console's own origin alone (see CaddyProxyManager).
parent.postMessage(location.href, location.origin);
