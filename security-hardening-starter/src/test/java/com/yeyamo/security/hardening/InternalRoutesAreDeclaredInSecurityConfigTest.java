package com.yeyamo.security.hardening;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * H1.1 - Tout service qui expose des routes internes doit les declarer dans sa
 * chaine de securite.
 *
 * <p><strong>L'incident.</strong> {@code InternalServiceTokenFilter} ne peut
 * verifier {@code X-Internal-Token} que si la requete lui parvient. Il est
 * enregistre par {@code FilterRegistrationBean}
 * ({@code HardeningAutoConfiguration:66}) a l'ordre
 * {@code HIGHEST_PRECEDENCE + 5}, donc AVANT la chaine de Spring Security -- mais
 * un service dont la configuration ne declare aucune regle pour
 * {@code /internal/**} laisse ces chemins tomber dans
 * {@code .anyRequest().authenticated()}. Les appels de service a service ne
 * portent pas de JWT : Spring Security repond 401 en une milliseconde. En
 * production, user-service a refuse ainsi toutes les routes internes pendant
 * plus de trente heures et le fil est reste indisponible.</p>
 *
 * <p><strong>Pourquoi ce test est structurel.</strong> Un test de contrat par
 * service ne protege que les services qui en ont un. Celui-ci balaie l'arbre
 * entier : des qu'un service expose une nouvelle route interne sans la regle, il
 * devient rouge. Il appartient au starter parce que c'est le starter qui porte
 * le filtre et donc le contrat.</p>
 *
 * <p>{@code permitAll} sur {@code /internal/**} n'OUVRE PAS la route : il ouvre
 * la chaine de securite pour que le filtre interne fasse le controle. La
 * protection elle-meme est verifiee par
 * {@code InternalServiceTokenFilterTests} et, par service, par les tests de
 * contrat {@code InternalRoutesAreReachableTest}.</p>
 */
class InternalRoutesAreDeclaredInSecurityConfigTest {

    /** La regle, ecrite telle qu'elle doit apparaitre dans une configuration. */
    private static final String REQUIRED_RULE = "requestMatchers(\"/internal/**\")";

    @Test
    @DisplayName("tout service exposant /internal expose aussi la regle de securite correspondante")
    void everyServiceWithInternalRoutesDeclaresTheRule() throws IOException {
        List<String> offenders = new ArrayList<>();
        int checked = 0;

        for (Path service : services()) {
            Path main = service.resolve("src/main/java");
            if (!Files.isDirectory(main)) {
                continue;
            }
            List<Path> sources = javaFiles(main);
            if (!declaresInternalRoutes(sources)) {
                continue;
            }
            List<Path> configs = sources.stream()
                    .filter(path -> path.getFileName().toString().endsWith("SecurityConfig.java"))
                    .toList();
            if (configs.isEmpty()) {
                // Pas de chaine de securite dans ce service : rien ne peut refuser
                // la requete avant le filtre interne. Ce n'est donc pas le defaut.
                continue;
            }
            checked++;
            boolean declared = false;
            for (Path config : configs) {
                if (read(config).contains(REQUIRED_RULE)) {
                    declared = true;
                    break;
                }
            }
            if (!declared) {
                offenders.add(service.getFileName().toString());
            }
        }

        assertTrue(checked >= 9,
                "le balayage n'a trouve que " + checked + " service(s) a routes internes, "
                        + "il devrait en voir au moins neuf : le test ne balaie probablement pas l'arbre");
        assertTrue(offenders.isEmpty(),
                "ces services exposent des routes /internal sans declarer "
                        + REQUIRED_RULE + ".permitAll() dans leur chaine de securite, "
                        + "leurs appelants recevront 401 : " + offenders);
    }

    /** Une route interne, declaree par annotation de correspondance. */
    private boolean declaresInternalRoutes(List<Path> sources) throws IOException {
        for (Path source : sources) {
            String code = read(source);
            if (code.contains("(\"/internal/") || code.contains("(\"/internal\"")
                    || code.contains("\"/internal/")) {
                if (code.contains("RequestMapping") || code.contains("GetMapping")
                        || code.contains("PostMapping") || code.contains("PutMapping")
                        || code.contains("DeleteMapping")) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Les modules du depot, le starter lui-meme exclu. */
    private List<Path> services() throws IOException {
        try (Stream<Path> entries = Files.list(Path.of(".."))) {
            return entries
                    .filter(Files::isDirectory)
                    .filter(path -> Files.isRegularFile(path.resolve("pom.xml")))
                    .filter(path -> !path.getFileName().toString()
                            .toLowerCase(Locale.ROOT).contains("security-hardening-starter"))
                    .sorted()
                    .toList();
        }
    }

    private List<Path> javaFiles(Path root) throws IOException {
        try (Stream<Path> paths = Files.walk(root)) {
            return paths.filter(path -> path.getFileName().toString().endsWith(".java")).toList();
        }
    }

    private String read(Path path) throws IOException {
        return Files.readString(path, StandardCharsets.UTF_8).replace("\r\n", "\n");
    }
}
