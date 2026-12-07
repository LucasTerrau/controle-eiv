package br.com.lucasterra.eiv.processo;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.binder.MeterBinder;
import org.springframework.stereotype.Component;

/**
 * Publica no Prometheus quantos processos há em cada situação do prazo,
 * como eiv_processos{situacao="VENCIDO"}. O valor é calculado na hora
 * em que o Prometheus lê as métricas.
 */
@Component
class MetricasProcessos implements MeterBinder {

    private final ProcessoEivService service;

    MetricasProcessos(ProcessoEivService service) {
        this.service = service;
    }

    @Override
    public void bindTo(MeterRegistry registry) {
        for (SituacaoPrazo situacao : SituacaoPrazo.values()) {
            Gauge.builder("eiv.processos", service, s -> s.contarPorSituacao().getOrDefault(situacao, 0L))
                    .description("Processos de EIV por situação do prazo")
                    .tag("situacao", situacao.name())
                    .register(registry);
        }
    }
}
