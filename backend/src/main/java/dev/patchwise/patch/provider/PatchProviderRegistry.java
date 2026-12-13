package dev.patchwise.patch.provider;

import dev.patchwise.diagnosis.provider.DiagnosisAiProperties;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

@Component
public class PatchProviderRegistry {

    private final Map<String, PatchGenerationProvider> providers;
    private final DiagnosisAiProperties properties;

    public PatchProviderRegistry(
            List<PatchGenerationProvider> providerList,
            DiagnosisAiProperties properties) {
        this.providers = providerList.stream()
                .collect(Collectors.toMap(PatchGenerationProvider::providerName, Function.identity()));
        this.properties = properties;
    }

    public PatchGenerationProvider resolve(String requestedProvider) {
        String name = (requestedProvider == null || requestedProvider.isBlank())
                ? properties.getProvider()
                : requestedProvider.trim().toLowerCase();

        PatchGenerationProvider provider = providers.get(name);
        if (provider == null) {
            throw new IllegalArgumentException("Unsupported patch generation provider: " + name);
        }
        return provider;
    }
}
