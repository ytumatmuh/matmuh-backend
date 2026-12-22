package com.matmuh.matmuhsite.core.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverters;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.ArrayList;

@Configuration
public class MultipartJsonConverterConfig implements WebMvcConfigurer {

    @Override
    public void configureMessageConverters(HttpMessageConverters.ServerBuilder builder) {
        builder.configureMessageConverters(converter -> {
            if (converter instanceof JacksonJsonHttpMessageConverter jsonConverter) {
                var supported = new ArrayList<>(jsonConverter.getSupportedMediaTypes());
                if (!supported.contains(MediaType.TEXT_PLAIN)) {
                    supported.add(MediaType.TEXT_PLAIN);
                }
                if (!supported.contains(MediaType.APPLICATION_OCTET_STREAM)) {
                    supported.add(MediaType.APPLICATION_OCTET_STREAM);
                }
                jsonConverter.setSupportedMediaTypes(supported);
            }
        });
    }
}
