package com.matmuh.matmuhsite.core.config;

import com.matmuh.matmuhsite.core.properties.AzureProperties;
import lombok.RequiredArgsConstructor;
import com.matmuh.matmuhsite.core.properties.FrontendProperties;
import com.matmuh.matmuhsite.core.security.oauth2.FrontendCallbackCapturingResolver;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.http.converter.FormHttpMessageConverter;
import org.springframework.security.oauth2.client.InMemoryOAuth2AuthorizedClientService;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientService;
import org.springframework.security.oauth2.client.endpoint.OAuth2AccessTokenResponseClient;
import org.springframework.security.oauth2.client.endpoint.OAuth2AuthorizationCodeGrantRequest;
import org.springframework.security.oauth2.client.endpoint.RestClientAuthorizationCodeTokenResponseClient;
import org.springframework.security.oauth2.client.http.OAuth2ErrorResponseErrorHandler;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.DefaultOAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestCustomizers;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.core.http.converter.OAuth2AccessTokenResponseHttpMessageConverter;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Duration;

@Configuration
@RequiredArgsConstructor
public class OAuth2Config {

   private final AzureProperties azureProperties;

    @Bean
    public ClientRegistrationRepository clientRegistrationRepository() {
        AzureProperties.Registration reg = azureProperties.getRegistration().get("azure");
        AzureProperties.Provider prov = azureProperties.getProvider().get("azure");

        ClientRegistration azureRegistration = ClientRegistration
                .withRegistrationId("azure")
                .clientId(reg.getClientId())
                .clientSecret(reg.getClientSecret())
                .clientAuthenticationMethod(new ClientAuthenticationMethod(reg.getClientAuthenticationMethod()))
                .authorizationGrantType(new AuthorizationGrantType(reg.getAuthorizationGrantType()))
                .redirectUri(reg.getRedirectUri())
                .scope(reg.getScope().toArray(new String[0]))
                .authorizationUri(prov.getAuthorizationUri())
                .tokenUri(prov.getTokenUri())
                .jwkSetUri(prov.getJwkSetUri())
                .userNameAttributeName(prov.getUserNameAttribute())
                .clientName(reg.getClientName())
                .build();

        return new InMemoryClientRegistrationRepository(azureRegistration);
    }

    @Bean
    public OAuth2AuthorizationRequestResolver authorizationRequestResolver(
            ClientRegistrationRepository clientRegistrationRepository,
            FrontendProperties frontendProperties) {

        String redirectUri = azureProperties.getRegistration().get("azure").getRedirectUri();

        DefaultOAuth2AuthorizationRequestResolver resolver =
                new DefaultOAuth2AuthorizationRequestResolver(
                        clientRegistrationRepository,
                        "/api/oauth2/microsoft"
                );

        resolver.setAuthorizationRequestCustomizer(
                OAuth2AuthorizationRequestCustomizers.withPkce()
                        .andThen(customizer -> customizer.redirectUri(redirectUri)));

        return new FrontendCallbackCapturingResolver(resolver, frontendProperties);
    }

    // Dönüştürücüler ve hata işleyici Spring Security'nin kendi varsayılanları: istek fabrikasını vermenin
    // tek yolu RestClient'ı baştan kurmak. Süre sınırı yokken susan Microsoft giriş isteğini askıda tutuyordu.
    @Bean
    public OAuth2AccessTokenResponseClient<OAuth2AuthorizationCodeGrantRequest> authorizationCodeTokenClient(
            @Value("${app.oauth2.token-timeout:10s}") Duration timeout) {
        var requestFactory = new JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(timeout).build());
        requestFactory.setReadTimeout(timeout);

        var client = new RestClientAuthorizationCodeTokenResponseClient();
        client.setRestClient(RestClient.builder()
                .requestFactory(requestFactory)
                .configureMessageConverters(converters -> converters
                        .addCustomConverter(new FormHttpMessageConverter())
                        .addCustomConverter(new OAuth2AccessTokenResponseHttpMessageConverter()))
                .defaultStatusHandler(new OAuth2ErrorResponseErrorHandler())
                .build());
        return client;
    }

    @Bean
    public OAuth2AuthorizedClientService authorizedClientService(
            ClientRegistrationRepository clientRegistrationRepository) {
        return new InMemoryOAuth2AuthorizedClientService(clientRegistrationRepository);
    }
}