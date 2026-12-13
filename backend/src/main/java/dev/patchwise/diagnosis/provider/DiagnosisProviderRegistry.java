package dev.patchwise.diagnosis.provider;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

@Component
public class DiagnosisProviderRegistry {

    private final Map<String, DiagnosisAiProvider> providers;
    private final DiagnosisAiProperties properties;

    public DiagnosisProviderRegistry(
            List<DiagnosisAiProvider> providerList,
            DiagnosisAiProperties properties) {
        this.providers = providerList.stream()
                .collect(Collectors.toMap(DiagnosisAiProvider::providerName, Function.identity()));
        this.properties = properties;
    }

    public DiagnosisAiProvider resolve(String requestedProvider) {
        String name = (requestedProvider == null || requestedProvider.isBlank())
                ? properties.getProvider()
                : requestedProvider.trim().toLowerCase();

        DiagnosisAiProvider provider = providers.get(name);
        if (provider == null) {
            throw new IllegalArgumentException("Unsupported AI diagnosis provider: " + name);
        }
        return provider;
    }
}
