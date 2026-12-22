package com.matmuh.matmuhsite.core.security.oauth2;

import org.springframework.core.NestedExceptionUtils;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;

import java.io.IOException;

// Frontend bu değerleri metne çevirir (matmuh-frontend, SignInError.jsx); tanımadığına genel mesaj gösterir.
public final class LoginErrorCodes {

    public static final String TENANT = "tenant";
    public static final String EMAIL = "email";
    public static final String DEPARTMENT = "department";
    public static final String BLOCKED = "blocked";
    public static final String UNAVAILABLE = "unavailable";
    public static final String INCOMPLETE = "incomplete";
    public static final String FAILED = "failed";

    private LoginErrorCodes() {}

    // Microsoft yanıt verip reddettiyse (4xx) yeniden denemek işe yaramaz; "ulaşılamadı" demek yanıltırdı.
    public static String ofMicrosoftFailure(Throwable failure) {
        for (var cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof IOException
                    || cause instanceof HttpServerErrorException
                    || cause instanceof HttpClientErrorException.TooManyRequests) {
                return UNAVAILABLE;
            }
        }
        return FAILED;
    }

    // Mesaj loglanmaz: Microsoft'un yanıtı ya da veritabanı hatası e-posta adresini içerebilir.
    static String describe(Throwable failure) {
        return failure.getClass().getSimpleName() + " / "
                + NestedExceptionUtils.getMostSpecificCause(failure).getClass().getSimpleName();
    }
}
