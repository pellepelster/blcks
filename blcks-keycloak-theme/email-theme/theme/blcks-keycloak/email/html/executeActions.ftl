<#-- Base executeActions.ftl, with the body selected by the actions: a registration
     sends VERIFY_EMAIL, the email for an address that has an account does not. -->
<#outputformat "plainText">
<#assign requiredActionsText><#if requiredActions??><#list requiredActions><#items as reqActionItem>${msg("requiredAction.${reqActionItem}")}<#sep>, </#sep></#items></#list></#if></#assign>
<#assign bodyKey><#if requiredActions?? && requiredActions?seq_contains("VERIFY_EMAIL")>executeActionsBodyHtml<#else>accountExistsBodyHtml</#if></#assign>
</#outputformat>

<#import "template.ftl" as layout>
<@layout.emailLayout>
${kcSanitize(msg(bodyKey, link, linkExpiration, realmName, requiredActionsText, linkExpirationFormatter(linkExpiration)))?no_esc}
</@layout.emailLayout>
