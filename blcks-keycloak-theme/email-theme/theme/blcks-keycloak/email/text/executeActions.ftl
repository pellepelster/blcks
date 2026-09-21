<#ftl output_format="plainText">
<#-- Base executeActions.ftl, with the body selected by the actions: a registration
     sends VERIFY_EMAIL, the email for an address that has an account does not. -->
<#import "template.ftl" as layout>
<#assign requiredActionsText><#if requiredActions??><#list requiredActions><#items as reqActionItem>${msg("requiredAction.${reqActionItem}")}<#sep>, </#items></#list></#if></#assign>
<#assign bodyKey><#if requiredActions?? && requiredActions?seq_contains("VERIFY_EMAIL")>executeActionsBody<#else>accountExistsBody</#if></#assign>
<@layout.emailLayout>
${msg(bodyKey, link, linkExpiration, realmName, requiredActionsText, linkExpirationFormatter(linkExpiration))}
</@layout.emailLayout>
