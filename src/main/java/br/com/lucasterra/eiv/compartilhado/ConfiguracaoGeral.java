package br.com.lucasterra.eiv.compartilhado;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.validation.autoconfigure.ValidationConfigurationCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;
import java.time.ZoneId;

@Configuration
@EnableConfigurationProperties(EivProperties.class)
public class ConfiguracaoGeral {

    /** Relógio no fuso de Brasília; os testes substituem por um relógio fixo. */
    @Bean
    public Clock clock() {
        return Clock.system(ZoneId.of("America/Sao_Paulo"));
    }

    /**
     * Faz o @PastOrPresent e as outras validações de data usarem o mesmo relógio
     * do sistema. Sem isso a validação olha a data real do computador e ignora
     * o relógio fixo dos testes.
     */
    @Bean
    public ValidationConfigurationCustomizer relogioNaValidacao(Clock clock) {
        return configuracao -> configuracao.clockProvider(() -> clock);
    }
}
