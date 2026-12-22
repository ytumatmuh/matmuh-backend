package com.matmuh.matmuhsite.core.security.oauth2;

import com.matmuh.matmuhsite.core.properties.FrontendProperties;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class LoginReturnAddress {

    private final FrontendProperties frontendProperties;

    public String resolve(HttpServletRequest request) {
        var session = request.getSession(false);
        if (session != null
                && session.getAttribute(FrontendCallbackCapturingResolver.SESSION_KEY) instanceof String requested
                && frontendProperties.isAllowedCallback(requested)) {
            return requested;
        }
        return frontendProperties.getCallbackUrl();
    }

    public String resolveWithError(HttpServletRequest request, String code) {
        var target = resolve(request);
        // Giriş sayfanın bir bölümünden (#...) başlamış olabilir; sona eklenen parametre bölümün adına karışırdı.
        var hash = target.indexOf('#');
        var address = hash < 0 ? target : target.substring(0, hash);
        var fragment = hash < 0 ? "" : target.substring(hash);
        return address + (address.contains("?") ? "&" : "?") + "error=" + code + fragment;
    }
}
