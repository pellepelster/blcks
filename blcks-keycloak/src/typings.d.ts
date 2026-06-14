// Asset imports (e.g. `import logoUrl from './logo.png'`) resolve to the
// bundler-emitted URL string. Keycloakify rewrites these to the theme's
// `resourcesPath` at build time, so the asset is served from the theme JAR.
declare module '*.png' {
    const url: string;
    export default url;
}
