// A file of its own, because the headers of the node do not allow scripts inside of the page.
window.addEventListener('load', () => {
  const ui = SwaggerUIBundle({
    url: 'openapi.json',
    dom_id: '#swagger-ui',
    deepLinking: true,
    presets: [SwaggerUIBundle.presets.apis],
    layout: 'BaseLayout',
    // Would send the address of the description to a server on the internet.
    validatorUrl: null,
    onComplete: () => {
      // The login of the web app, see session.ts. Without it, a token can still be entered.
      const token = sessionStorage.getItem('blcks-token');
      if (token) {
        ui.preauthorizeApiKey('token', token);
      }
    },
  });
});
