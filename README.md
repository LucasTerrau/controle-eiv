# Controle de Prazos de EIV

[![CI](https://github.com/LucasTerrau/controle-eiv/actions/workflows/ci.yml/badge.svg)](https://github.com/LucasTerrau/controle-eiv/actions/workflows/ci.yml)

API REST para acompanhar os prazos de análise de processos de **Estudo de Impacto de Vizinhança (EIV)** em uma prefeitura.

## Por que este projeto existe

Em 2025 estagiei na Secretaria de Planejamento da Prefeitura de Passos (MG), onde acompanhei processos de EIV em planilhas. Automatizei parte desse controle no Google Sheets e fiquei pensando em como ele seria como sistema: com alertas automáticos, regras de prazo testadas e os dados em um banco.

Este projeto é essa ideia posta em prática, feita para estudar Java e Spring Boot. As regras de prazo são simplificadas e não seguem a legislação de nenhum município específico. Todos os dados de exemplo são fictícios.

## O que ele faz

- Cadastra processos de EIV com protocolo, empreendimento, requerente, endereço e engenheiro responsável.
- Calcula o **vencimento da análise** a partir da data de protocolo e do prazo (30 dias por padrão, configurável).
- Classifica cada processo como `NO_PRAZO`, `VENCE_EM_BREVE`, `VENCIDO`, `SUSPENSO` ou `CONCLUIDO`.
- **Suspende o prazo** enquanto o processo está `AGUARDANDO_DOCUMENTOS` e soma os dias parados ao vencimento quando a análise volta.
- Lista os **alertas**: processos em análise vencidos ou que vencem nos próximos 7 dias, do mais urgente para o menos urgente.
- Mostra um **resumo** com a contagem de processos por situação.
- Impede protocolo duplicado e a reabertura de processos já aprovados ou reprovados.

## Tecnologias

Java 21 · Spring Boot 4 (Web MVC, Data JPA, Validation, Actuator) · PostgreSQL · H2 · Flyway · JUnit 5 + AssertJ + MockMvc · OpenAPI/Swagger · Docker · Micrometer + Prometheus + Grafana · Kubernetes (kind) · GitHub Actions

## Como rodar

**Opção 1: só com Java 21 (banco H2 em memória)**

```bash
./mvnw spring-boot:run
```

No Windows, use `mvnw.cmd spring-boot:run`. A API sobe em `http://localhost:8080` já com 5 processos de exemplo.

- Documentação interativa (Swagger): http://localhost:8080/swagger-ui.html
- Console do banco H2: http://localhost:8080/h2-console (JDBC URL `jdbc:h2:mem:eiv`, usuário `sa`)

**Opção 2: com Docker (PostgreSQL, Prometheus e Grafana)**

```bash
docker compose up --build
```

Sobe a API, o banco e a parte de monitoramento descrita mais abaixo.

**Testes**

```bash
./mvnw test
```

São 22 testes: regras de prazo na entidade, cálculo da situação com data fixa, a API de ponta a ponta e os endpoints de monitoramento e de saúde.

## Monitoramento

A API publica métricas pelo Spring Boot Actuator com o Micrometer, e o `docker compose` sobe junto um Prometheus e um Grafana já configurados.

| Serviço | Endereço | O que tem lá |
|---|---|---|
| Health check | http://localhost:8080/actuator/health | `UP` quando a API e o banco estão respondendo |
| Métricas | http://localhost:8080/actuator/prometheus | Tudo o que o Prometheus coleta, em texto |
| Prometheus | http://localhost:9090 | Consultas em PromQL e os alertas em `/alerts` |
| Grafana | http://localhost:3000 | Painel "Controle de EIV", aberto sem login (para editar, `admin`/`admin`) |

Além das métricas padrão (requisições, tempo de resposta, memória da JVM), a API tem uma métrica própria, `eiv_processos`, com quantos processos há em cada situação do prazo. Assim dá para acompanhar o negócio no mesmo painel da infraestrutura.

O painel mostra se a API está no ar, quantos processos estão vencidos ou vencem nos próximos 7 dias, requisições por rota, tempo de resposta (p95), respostas com erro e memória.

Os alertas ficam em [`monitoramento/prometheus/alertas.yml`](monitoramento/prometheus/alertas.yml):

- `ApiForaDoAr`: o Prometheus não consegue ler a API há 1 minuto.
- `ErrosNaApi`: a API devolve erro 5xx há 5 minutos.
- `ProcessosVencidos`: existe processo com o prazo de análise vencido.

Num ambiente de verdade, o `/actuator/prometheus` não ficaria aberto para a internet, e os alertas iriam para um Alertmanager que avisa por e-mail ou chat.

## Kubernetes

Os manifestos ficam em [`k8s/`](k8s) e são juntados pelo Kustomize:

- **Namespace** `controle-eiv`, para separar tudo do resto do cluster.
- **PostgreSQL** num StatefulSet com disco próprio (PersistentVolumeClaim de 1 GB), um Service e um Secret com usuário e senha.
- **API** num Deployment com 2 réplicas, um ConfigMap com o perfil `postgres` e o endereço do banco, e um Service na porta 80.

Antes da API, cada pod roda um `initContainer` que só termina quando o PostgreSQL aceita conexões. Sem ele, a API subia antes do banco e reiniciava algumas vezes até achar o PostgreSQL (o CI mostrou 2 reinícios por réplica). Agora o CI falha se alguma réplica reiniciar na subida.

Cada réplica da API tem limite de memória e três probes, que usam os endpoints do Actuator:

| Probe | Endpoint | Para que serve |
|---|---|---|
| `startupProbe` | `/actuator/health/liveness` | Dá até 150 segundos para o Java subir antes de as outras probes valerem |
| `livenessProbe` | `/actuator/health/liveness` | Se a API travar, o Kubernetes reinicia o container |
| `readinessProbe` | `/actuator/health/readiness` | O pod só recebe requisições do Service quando está pronto |

Para testar num cluster local com o [kind](https://kind.sigs.k8s.io) (precisa de Docker):

```bash
kind create cluster --name eiv
docker build -t ghcr.io/lucasterrau/controle-eiv:latest .
kind load docker-image ghcr.io/lucasterrau/controle-eiv:latest --name eiv
kubectl apply -k k8s
kubectl -n controle-eiv rollout status deployment/controle-eiv
kubectl -n controle-eiv port-forward service/controle-eiv 8080:80
```

No cluster a API sobe sem os processos de exemplo (`EIV_DADOS_EXEMPLO=false`), porque as duas réplicas tentariam cadastrá-los ao mesmo tempo. O Secret está no Git só por ser um projeto de estudo. Num cluster de verdade, a senha viria de um cofre de segredos.

## Integração contínua

O GitHub Actions roda o arquivo [`.github/workflows/ci.yml`](.github/workflows/ci.yml) a cada push na `main` e em cada pull request, em quatro jobs:

1. **Testes:** instala o Java 21, roda `./mvnw verify` e, se algum teste falhar, guarda o relatório do Surefire para download.
2. **Imagem Docker:** só começa se os testes passarem. Monta a imagem pelo `Dockerfile`, sobe o container e espera a API responder em `/actuator/health`. Na `main`, publica a imagem no GitHub Container Registry (`ghcr.io/lucasterrau/controle-eiv`) com a tag do commit e a `latest`.
3. **Prometheus e Grafana:** também depende dos testes. Confere a configuração e os alertas com o `promtool`, sobe tudo com `docker compose`, espera o Prometheus ler as métricas da API e verifica se o painel do Grafana foi carregado.
4. **Kubernetes (kind):** também depende dos testes. Cria um cluster Kubernetes de teste dentro do próprio runner, carrega a imagem, aplica os manifestos, espera o banco e as duas réplicas ficarem prontos e confere se nenhuma réplica reiniciou na subida. Depois cadastra um processo pelo Service, confere se ele aparece na listagem, apaga um dos pods e espera o Kubernetes criar outro no lugar.

O pull request só deve entrar na `main` com os quatro jobs verdes.

## Endpoints

| Método | Rota | Descrição |
|---|---|---|
| `POST` | `/api/processos` | Cadastra um processo |
| `GET` | `/api/processos?status=&situacao=` | Lista os processos ordenados pelo vencimento, com filtros opcionais |
| `GET` | `/api/processos/{id}` | Busca um processo |
| `PUT` | `/api/processos/{id}` | Atualiza os dados de um processo |
| `PATCH` | `/api/processos/{id}/status` | Muda o status (`EM_ANALISE`, `AGUARDANDO_DOCUMENTOS`, `APROVADO`, `REPROVADO`) |
| `DELETE` | `/api/processos/{id}` | Exclui um processo |
| `GET` | `/api/processos/alertas` | Processos vencidos ou vencendo |
| `GET` | `/api/processos/resumo` | Contagem por situação do prazo |

Exemplo de cadastro:

```bash
curl -X POST http://localhost:8080/api/processos \
  -H "Content-Type: application/json" \
  -d '{
    "numeroProtocolo": "EIV-2026-0150",
    "empreendimento": "Academia Corpo em Forma",
    "requerente": "Corpo em Forma Ltda.",
    "endereco": "Rua Sete, 77",
    "dataProtocolo": "2026-10-01",
    "prazoAnaliseDias": 45
  }'
```

Erros seguem o padrão Problem Details (RFC 9457). Um cadastro com campos faltando, por exemplo, retorna `400` com a lista dos campos inválidos.

## Decisões de projeto

- **Prazo em dias corridos.** Prefeituras diferentes contam prazos de formas diferentes. Aqui o prazo é configurável (`eiv.prazo-padrao-dias`), mas a contagem é sempre em dias corridos. Dias úteis seriam uma boa evolução.
- **Regra de suspensão dentro da entidade.** A lógica de somar os dias parados fica em `ProcessoEiv.alterarStatus`, e não no service, para que nenhum caminho do código consiga mudar o status sem atualizar o vencimento.
- **Data de hoje injetada (`Clock`).** O cálculo de "vencido" depende do dia atual. Com um `Clock` injetado, os testes fixam a data e não quebram com o passar do tempo. A validação `@PastOrPresent` usa o mesmo `Clock` (configurado em `ConfiguracaoGeral`), porque sem isso ela olha a data real do computador e um teste de "data no futuro" passava a falhar quando o calendário alcançava a data fixa.
- **Esquema versionado com Flyway.** O banco é criado por migrations, e o Hibernate só valida se as entidades batem com as tabelas.

## Próximos passos

- Contagem em dias úteis, considerando feriados municipais
- Envio de e-mail ao engenheiro responsável quando um processo entra nos alertas
- Autenticação e perfis (servidor, engenheiro, gestor)
- Escalar a API sozinho conforme o uso (HorizontalPodAutoscaler) e coletar as métricas do cluster com o Prometheus
- Tela web para consulta dos processos

---

Lucas Terra Wachsmuth · [LinkedIn](https://www.linkedin.com/in/lucasterrau) · [GitHub](https://github.com/LucasTerrau)
