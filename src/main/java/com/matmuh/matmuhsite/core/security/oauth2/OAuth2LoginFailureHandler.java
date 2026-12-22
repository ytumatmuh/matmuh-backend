package com.matmuh.matmuhsite.core.security.oauth2;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.web.DefaultRedirectStrategy;
import org.springframework.security.web.RedirectStrategy;
import org.springframework.security.web.authentication.AuthenticationFailureHandler;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.regex.Pattern;

@Component
@RequiredArgsConstructor
public class OAuth2LoginFailureHandler implements AuthenticationFailureHandler {

    private static final Pattern SAFE_ERROR = Pattern.compile("[A-Za-z0-9_.-]{1,64}");
    private static final Pattern MICROSOFT_ERROR_NUMBER = Pattern.compile("AADSTS\\d{1,10}");

    private final Logger logger = LoggerFactory.getLogger(OAuth2LoginFailureHandler.class);
    private final RedirectStrategy redirectStrategy = new DefaultRedirectStrategy();

    private final LoginReturnAddress returnAddress;

    // Oturum bilerek kapatılmaz: başka bir sekmede süren giriş aynı oturumdaki state'i kullanır.
    @Override
    public void onAuthenticationFailure(HttpServletRequest request, HttpServletResponse response,
                                        AuthenticationException exception) throws IOException {
        var code = codeOf(exception);
        if (LoginErrorCodes.INCOMPLETE.equals(code)) {
            logger.info("Microsoft girişi tamamlanmadı: {}", reasonOf(exception));
        } else {
            logger.warn("Microsoft girişi başarısız ({}): {}", code, reasonOf(exception));
        }
        redirectStrategy.sendRedirect(request, response, returnAddress.resolveWithError(request, code));
    }

    private static String codeOf(AuthenticationException exception) {
        return switch (errorOf(exception)) {
            case "access_denied", "consent_required",
                 "authorization_request_not_found", "invalid_state_parameter", "invalid_grant" -> LoginErrorCodes.INCOMPLETE;
            case "server_error", "temporarily_unavailable" -> LoginErrorCodes.UNAVAILABLE;
            default -> LoginErrorCodes.ofMicrosoftFailure(exception);
        };
    }

    // error ve error_description adres çubuğundan da gelebilir; loga olduğu gibi yazılmaz.
    private static String reasonOf(AuthenticationException exception) {
        var error = errorOf(exception);
        var number = MICROSOFT_ERROR_NUMBER.matcher(String.valueOf(exception.getMessage()));
        return (SAFE_ERROR.matcher(error).matches() ? error : "?")
                + (number.find() ? " " + number.group() : "")
                + ", " + LoginErrorCodes.describe(exception);
    }

    private static String errorOf(AuthenticationException exception) {
        return exception instanceof OAuth2AuthenticationException oauth2 ? oauth2.getError().getErrorCode() : "";
    }
}
