<#ftl output_format="plainText">
<#-- The text counterpart of html/template.ftl. Keycloak's base theme has an html layout
     only, thus each text email of this theme imports this macro to get the same footer. -->
<#macro emailLayout>
<#nested>

--
${msg("emailFooterSupport", properties.supportEmail)}
${msg("emailFooterProvider")}
${msg("emailFooterImprint")}: ${properties.consoleUrl}/imprint
</#macro>
