<#ftl output_format="plainText">
<#-- Base password-reset.ftl, wrapped in the text layout so it carries the footer.
     The body text is the theme's own (passwordResetBody in the messages files). -->
<#import "template.ftl" as layout>
<@layout.emailLayout>
${msg("passwordResetBody", link, linkExpiration, realmName, linkExpirationFormatter(linkExpiration))}
</@layout.emailLayout>
