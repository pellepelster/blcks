<#-- Solidblocks-branded HTML email layout. Mirrors the login theme: light
     #f5f7fb background, the same logo, a "Solidblocks" heading and a white
     rounded card with a soft shadow. Inline styles for mail-client support. -->
<#macro emailLayout>
<!DOCTYPE html>
<html xmlns="http://www.w3.org/1999/xhtml">
<head>
    <meta charset="utf-8"/>
    <meta name="viewport" content="width=device-width, initial-scale=1.0"/>
</head>
<body style="margin:0; padding:0; background-color:#f5f7fb; -webkit-font-smoothing:antialiased; font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,Helvetica,Arial,sans-serif;">
    <table role="presentation" width="100%" cellpadding="0" cellspacing="0" style="background-color:#f5f7fb;">
        <tr>
            <td align="center" style="padding:40px 16px;">
                <table role="presentation" width="100%" cellpadding="0" cellspacing="0" style="max-width:448px; width:100%;">
                    <tr>
                        <td align="center" style="padding-bottom:24px;">
                            <img src="data:image/png;base64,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" alt="Solidblocks" height="64" style="display:block; max-height:64px; height:auto; border:0; outline:none; text-decoration:none;"/>
                            <div style="padding-top:12px; font-size:24px; font-weight:600; color:#212529;">Solidblocks</div>
                        </td>
                    </tr>
                    <tr>
                        <td style="background-color:#ffffff; border-radius:8px; box-shadow:0 .125rem .25rem rgba(0,0,0,.075); padding:32px; color:#212529; font-size:15px; line-height:1.5;">
                            <#nested>
                        </td>
                    </tr>
                </table>
            </td>
        </tr>
    </table>
</body>
</html>
</#macro>
