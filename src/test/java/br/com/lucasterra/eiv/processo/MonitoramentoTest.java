package br.com.lucasterra.eiv.processo;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.micrometer.metrics.test.autoconfigure.AutoConfigureMetrics;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;

import static org.hamcrest.Matchers.matchesRegex;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Confere os endpoints que o Prometheus, o Docker e o Kubernetes usam, com a data fixada em 05/10/2026. */
@SpringBootTest(properties = "eiv.dados-exemplo=false")
@AutoConfigureMetrics
class MonitoramentoTest {

    static final LocalDate HOJE = LocalDate.of(2026, 10, 5);

    @TestConfiguration
    static class RelogioFixo {
        @Bean
        @Primary
        Clock relogioFixo() {
            ZoneId fuso = ZoneId.of("America/Sao_Paulo");
            return Clock.fixed(HOJE.atStartOfDay(fuso).toInstant(), fuso);
        }
    }

    @Autowired
    WebApplicationContext contexto;

    @Autowired
    ProcessoEivRepository repository;

    MockMvc mvc;

    @BeforeEach
    void preparar() {
        repository.deleteAll();
        mvc = MockMvcBuilders.webAppContextSetup(contexto).build();
    }

    private void salvar(String protocolo, LocalDate dataProtocolo) {
        repository.save(new ProcessoEiv(protocolo, "Supermercado", "Mercado Ltda.", "Av. Central, 100",
                null, dataProtocolo, 30, null));
    }

    @Test
    void healthDizQueAApiEstaNoAr() throws Exception {
        mvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    void probesDoKubernetesRespondem() throws Exception {
        mvc.perform(get("/actuator/health/liveness"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
        mvc.perform(get("/actuator/health/readiness"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    void prometheusMostraQuantosProcessosHaEmCadaSituacao() throws Exception {
        salvar("EIV-2026-0101", LocalDate.of(2026, 8, 1));   // venceu em 31/08
        salvar("EIV-2026-0102", LocalDate.of(2026, 8, 10));  // venceu em 09/09
        salvar("EIV-2026-0103", LocalDate.of(2026, 10, 1));  // vence em 31/10

        mvc.perform(get("/actuator/prometheus"))
                .andExpect(status().isOk())
                .andExpect(content().string(matchesRegex(
                        "(?sm).*^eiv_processos[{][^}]*situacao=.VENCIDO.[^}]*} 2([.]0)?$.*")))
                .andExpect(content().string(matchesRegex(
                        "(?sm).*^eiv_processos[{][^}]*situacao=.NO_PRAZO.[^}]*} 1([.]0)?$.*")));
    }
}
