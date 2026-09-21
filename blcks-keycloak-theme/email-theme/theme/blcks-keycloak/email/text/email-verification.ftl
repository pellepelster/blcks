<#ftl output_format="plainText">
<#-- Base email-verification.ftl, wrapped in the text layout so it carries the footer.
     Keycloak sends this one from the verify-email page, when a person logs in before
     the activation finished (the registration sets VERIFY_EMAIL on the user). -->
<#import "template.ftl" as layout>
<@layout.emailLayout>
${msg("emailVerificationBody", link, linkExpiration, realmName, linkExpirationFormatter(linkExpiration))}
</@layout.emailLayout>
