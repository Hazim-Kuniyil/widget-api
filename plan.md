# Dummy Project Build Plan — Java + Postgres + OpenShift (event-driven)

**Goal:** A Java web API you can hit with `curl`, talking to a Postgres container, with an event-driven flow, deployed to an OpenShift cluster via IaC. Built on WSL Ubuntu.

**Audience note (you):** Strong Python/JS, light Java, new to OpenShift. The plan front-loads the unfamiliar parts and uses tests as the verification backbone so AI agents have a tight feedback loop.

**Suggested pace:** ~4–6 evenings. Phases 0–2 (local app + events) are the bulk of the *learning*. Phases 3–5 (containerize → deploy → IaC) are where OpenShift becomes real. Phase 6 (AI tooling) is woven in but called out separately so you can demo it to the team.

> **Build order rationale:** Do it *manually* once before automating. You'll deploy by hand with `oc` so you actually feel Routes and Security Context Constraints, then wrap it in IaC. Doing the manual step first makes the IaC obvious instead of magic.

---

## Versions used in this plan

| Thing | Version | Notes |
|---|---|---|
| Java | 21 (LTS, Temurin) | Most tutorials/SO answers target 17/21. Match the real codebase if it differs. |
| Spring Boot | 3.5.x | Best learning material. Spring Boot **4.0.x** is current (needs Java 17+); switch later if the team is on it. |
| Build tool | Maven | Gradle is fine too; Maven has more copy-paste examples. |
| Broker | Redpanda (Kafka API) locally | Kafka-API-compatible, far lighter than full Kafka for a laptop. Prod will likely be **Red Hat AMQ Streams** (= Kafka). Your code doesn't change. |
| Container build | Jib (Maven plugin) | No Dockerfile, produces reproducible images, plays nicely with OpenShift's random-UID requirement. |
| Cluster | Red Hat **Developer Sandbox** (free, hosted) | Recommended over local CRC on WSL — see Phase 4. |
| IaC | Terraform (k8s + helm providers) | Prod pattern is Helm + GitOps/Argo CD; we note where that fits. |

---

## Phase 0 — Set up the WSL Ubuntu environment

You'll do everything *inside* WSL, not Windows-side. Open your Ubuntu terminal.

### 0.1 Update the base system and give WSL enough memory

```bash
sudo apt update && sudo apt upgrade -y
sudo apt install -y curl wget git unzip zip build-essential ca-certificates gnupg lsb-release
```

Java + Testcontainers + a broker can be memory-hungry. On the **Windows side**, create/edit `C:\Users\<You>\.wslconfig` so WSL gets enough RAM, then `wsl --shutdown` from PowerShell to apply:

```ini
[wsl2]
memory=8GB
processors=4
```

Enable systemd inside WSL (needed if you run the Docker engine natively rather than via Docker Desktop). Edit `/etc/wsl.conf`:

```ini
[boot]
systemd=true
```

Then `wsl --shutdown` from PowerShell and reopen Ubuntu.

### 0.2 Java + Maven via SDKMAN (don't use apt's Java)

SDKMAN is the `pyenv`/`nvm` of the JVM world — lets you switch JDK and tool versions per project.

```bash
curl -s "https://get.sdkman.io" | bash
source "$HOME/.sdkman/bin/sdkman-init.sh"

sdk install java 21.0.11-tem     # Temurin 21 LTS (run `sdk list java` to confirm the latest patch)
sdk install maven
java -version    # verify
mvn -version
```

> **Python mental model:** `pom.xml` ≈ `pyproject.toml` + `requirements.txt` + a task runner. Maven downloads deps to `~/.m2/repository` (like a global venv cache). `mvn verify` ≈ "install deps, compile, run tests."

### 0.3 Docker (for the Postgres container + Testcontainers + Jib)

**Easiest path:** Install **Docker Desktop on Windows**, then enable *Settings → Resources → WSL Integration* for your Ubuntu distro. `docker` then works inside WSL with zero extra config, and Testcontainers auto-detects it.

**No-Docker-Desktop path** (native engine in WSL — needs the systemd step from 0.1):

```bash
curl -fsSL https://get.docker.com | sh
sudo usermod -aG docker $USER
# log out/in (or `newgrp docker`) so group membership applies
sudo systemctl enable --now docker
docker run hello-world    # verify
```

> Red Hat shops often use **Podman** instead of Docker. For this dummy, Docker is smoother because Testcontainers and Jib expect a Docker socket. You can revisit Podman later; note it for the team but don't block on it.

### 0.4 `oc` — the OpenShift CLI

`oc` is `kubectl` plus OpenShift extras (Routes, Projects, S2I builds).

```bash
cd /tmp
wget https://mirror.openshift.com/pub/openshift-v4/clients/ocp/stable/openshift-client-linux.tar.gz
tar xzf openshift-client-linux.tar.gz
sudo mv oc kubectl /usr/local/bin/
oc version --client
```

> When you create your Developer Sandbox (Phase 4), the web console gives you a copy-paste `oc login --token=... --server=...` command. You don't manage a kubeconfig by hand.

### 0.5 Terraform (or OpenTofu)

```bash
wget -O- https://apt.releases.hashicorp.com/gpg | \
  gpg --dearmor | sudo tee /usr/share/keyrings/hashicorp-archive-keyring.gpg > /dev/null
echo "deb [signed-by=/usr/share/keyrings/hashicorp-archive-keyring.gpg] \
  https://apt.releases.hashicorp.com $(lsb_release -cs) main" | \
  sudo tee /etc/apt/sources.list.d/hashicorp.list
sudo apt update && sudo apt install -y terraform
terraform -version
```

> Many teams have moved to **OpenTofu** (the open-source Terraform fork) — same HCL, drop-in `tofu` command. Ask your lead which the team standardizes on; the config in this plan works for either.

### 0.6 Claude Code (your actual mission's tooling)

The **native installer is now recommended** (no Node.js dependency) and works in WSL:

```bash
curl -fsSL https://claude.ai/install.sh | bash
claude --version
claude doctor      # checks your install/config
```

Alternatives if you need package-manager control: the signed **apt repo** (`sudo apt install claude-code` after adding Anthropic's keyring) or **npm** (`npm install -g @anthropic-ai/claude-code`, needs Node.js 18+). Native auto-updates in the background; apt/npm don't.

**Two gotchas:**
- Claude Code needs a paid plan (Pro/Max/Team/Enterprise) or a Console/API account — the free tier doesn't include it. Run `claude` and follow the browser login.
- If `ANTHROPIC_API_KEY` is set in your shell, Claude Code uses *that* (and bills API usage) instead of your subscription. Unset it if you want subscription login.

### 0.7 Editor (optional but recommended)

VS Code on Windows + the **WSL** extension + **Extension Pack for Java** gives you real Java IntelliSense against your WSL files. Open the project with `code .` from inside WSL.

**End of Phase 0 checklist:** `java -version`, `mvn -version`, `docker run hello-world`, `oc version --client`, `terraform -version`, `claude --version` all succeed.

---

## Phase 1 — Spring Boot API + Postgres, running locally

### 1.1 Scaffold from Spring Initializr

Generate the project (browser: https://start.spring.io, or curl). Pick: **Maven**, **Java 21**, **Spring Boot 3.5.x**, packaging Jar.

Dependencies to add: `Spring Web`, `Spring Data JPA`, `PostgreSQL Driver`, `Flyway Migration`, `Validation`, `Spring Boot Actuator`, `Testcontainers`. (We'll add `Spring for Apache Kafka` in Phase 2.)

curl one-liner:

```bash
curl https://start.spring.io/starter.zip \
  -d type=maven-project -d language=java -d javaVersion=21 \
  -d bootVersion=3.5.0 \
  -d groupId=com.example -d artifactId=widget-api -d name=widget-api \
  -d dependencies=web,data-jpa,postgresql,flyway,validation,actuator,testcontainers \
  -o widget-api.zip
unzip widget-api.zip -d widget-api && cd widget-api
```

### 1.2 Understand the layout (the DI mental model)

```
src/main/java/com/example/widgetapi/
  WidgetApiApplication.java   # entrypoint (@SpringBootApplication)
  widget/
    Widget.java               # @Entity  — a DB row
    WidgetRepository.java     # interface — Spring generates CRUD impl
    WidgetService.java        # @Service — business logic
    WidgetController.java     # @RestController — HTTP endpoints
    dto/WidgetRequest.java    # record — request body
src/main/resources/
  application.yml
  db/migration/V1__init.sql   # Flyway migration
```

> **The big conceptual jump from Python:** you don't instantiate `WidgetService` yourself. You annotate it `@Service`, declare it as a constructor parameter where you need it, and Spring's IoC container wires it in at startup. Prefer **constructor injection** (final fields set in the constructor) over field injection — it's testable and the team will expect it.

### 1.3 Local Postgres via Docker Compose

`compose.yaml` in the project root:

```yaml
services:
  db:
    image: postgres:16
    environment:
      POSTGRES_DB: widgets
      POSTGRES_USER: app
      POSTGRES_PASSWORD: app
    ports:
      - "5432:5432"
    volumes:
      - pgdata:/var/lib/postgresql/data
volumes:
  pgdata:
```

```bash
docker compose up -d
```

> Spring Boot 3.x can auto-start this compose file in dev if you add the `spring-boot-docker-compose` dependency — handy, but starting it manually first makes the wiring obvious.

### 1.4 Config + profiles

`application.yml`:

```yaml
spring:
  datasource:
    url: jdbc:postgresql://localhost:5432/widgets
    username: app
    password: app
  jpa:
    hibernate:
      ddl-auto: validate      # Flyway owns the schema, not Hibernate
    open-in-view: false
  flyway:
    enabled: true
management:
  endpoints:
    web:
      exposure:
        include: health,info   # /actuator/health = your readiness probe later
```

> **Never** let `ddl-auto` be `update` in anything real — Flyway/Liquibase owns schema changes via versioned SQL. You know PG, so this layer is your comfort zone. In OpenShift, `username`/`password`/`url` come from env vars / Secrets, not this file.

### 1.5 The vertical slice

`db/migration/V1__init.sql`:

```sql
CREATE TABLE widget (
  id         BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  name       TEXT NOT NULL,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
```

The four Java files (kept minimal):

```java
// Widget.java
@Entity @Table(name = "widget")
public class Widget {
  @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
  private String name;
  private Instant createdAt;
  // getters/setters (or use Lombok @Getter/@Setter if the team uses Lombok)
}

// WidgetRepository.java
public interface WidgetRepository extends JpaRepository<Widget, Long> { }

// WidgetService.java
@Service
public class WidgetService {
  private final WidgetRepository repo;
  public WidgetService(WidgetRepository repo) { this.repo = repo; }
  public Widget create(String name) {
    var w = new Widget();
    w.setName(name);
    w.setCreatedAt(Instant.now());
    return repo.save(w);
  }
  public List<Widget> all() { return repo.findAll(); }
}

// WidgetController.java
@RestController
@RequestMapping("/widgets")
public class WidgetController {
  private final WidgetService svc;
  public WidgetController(WidgetService svc) { this.svc = svc; }

  @PostMapping
  public Widget create(@RequestBody @Valid WidgetRequest req) { return svc.create(req.name()); }

  @GetMapping
  public List<Widget> list() { return svc.all(); }
}

// dto/WidgetRequest.java
public record WidgetRequest(@NotBlank String name) {}
```

### 1.6 Run it and curl it

```bash
mvn spring-boot:run
# in another terminal:
curl -s -X POST localhost:8080/widgets -H 'Content-Type: application/json' -d '{"name":"hello"}'
curl -s localhost:8080/widgets
curl -s localhost:8080/actuator/health
```

🎯 **Milestone 1:** JSON comes back. You have a working Java API on Postgres.

### 1.7 The verification backbone — Testcontainers

This is the highest-leverage thing you'll set up, because it gives any AI agent a real, fast way to check its own work. Testcontainers spins up a throwaway Postgres in Docker for the test, so you test against real PG, not an in-memory fake.

```java
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers
class WidgetApiIntegrationTest {
  @Container @ServiceConnection   // Spring Boot 3 auto-wires the datasource to this container
  static PostgreSQLContainer<?> pg = new PostgreSQLContainer<>("postgres:16");

  @Autowired TestRestTemplate rest;

  @Test
  void createsAndListsWidget() {
    rest.postForEntity("/widgets", new WidgetRequest("foo"), Widget.class);
    var listed = rest.getForObject("/widgets", Widget[].class);
    assertThat(listed).hasSize(1);
  }
}
```

```bash
mvn verify
```

🎯 **Milestone 2:** Green tests against a real Postgres. From here on, "done" means "tests pass."

---

## Phase 2 — Add the event-driven flow

Pattern: the POST endpoint **publishes an event** rather than writing directly; a **consumer** receives it and persists. This mirrors what "a lot of their code is event driven" means in practice.

### 2.1 Add a broker locally (Redpanda)

Add to `compose.yaml`:

```yaml
  broker:
    image: redpandadata/redpanda:latest
    command:
      - redpanda start
      - --smp 1 --overprovisioned
      - --kafka-addr PLAINTEXT://0.0.0.0:9092
      - --advertise-kafka-addr PLAINTEXT://localhost:9092
    ports:
      - "9092:9092"
```

```bash
docker compose up -d broker
```

### 2.2 Add Spring Kafka

In `pom.xml` add `spring-kafka`. In `application.yml`:

```yaml
spring:
  kafka:
    bootstrap-servers: localhost:9092
    consumer:
      group-id: widget-api
      auto-offset-reset: earliest
```

### 2.3 Publish on create, consume to persist

```java
// publisher: in the controller/service, send instead of (or before) saving
kafkaTemplate.send("widget-created", req.name());

// consumer
@Component
public class WidgetConsumer {
  private final WidgetService svc;
  public WidgetConsumer(WidgetService svc) { this.svc = svc; }

  @KafkaListener(topics = "widget-created", groupId = "widget-api")
  public void onCreated(String name) {
    svc.create(name);   // idempotency note below
  }
}
```

> **Concepts to internalize here** (interview-level for the real project): producer/consumer, topics, consumer groups, **at-least-once delivery** (so consumers must be **idempotent** — the same message may arrive twice), **dead-letter topics** for poison messages, and the **transactional outbox pattern** (write the DB row and the "to-publish" event in one transaction, publish separately) to avoid the dual-write problem. You don't have to implement the outbox in the dummy, but be able to explain why it exists.

### 2.4 Test the async flow

Testcontainers has a `KafkaContainer` (or `RedpandaContainer`). Write a test that POSTs, then **polls** `GET /widgets` with `Awaitility` until the consumer has persisted the row (async, so don't assert immediately).

🎯 **Milestone 3:** POST → event → consumer → DB, verified by a test.

---

## Phase 3 — Containerize (OpenShift-aware)

### 3.1 Build an image with Jib — no Dockerfile

Add the Jib Maven plugin to `pom.xml`, then:

```bash
mvn compile jib:dockerBuild      # builds straight into your local Docker daemon
docker run --rm -p 8080:8080 \
  -e SPRING_DATASOURCE_URL=jdbc:postgresql://host.docker.internal:5432/widgets \
  -e SPRING_DATASOURCE_USERNAME=app -e SPRING_DATASOURCE_PASSWORD=app \
  <your-image>
```

Note how config comes in via **environment variables** (`SPRING_DATASOURCE_URL` etc.) — Spring maps `SPRING_DATASOURCE_URL` → `spring.datasource.url` automatically. This is exactly how OpenShift will inject DB creds from a Secret.

### 3.2 The #1 OpenShift gotcha: arbitrary non-root UID

OpenShift's default Security Context Constraints (SCC) run your container as a **random high UID**, *not* root and *not* a fixed UID. Containers that assume they're root, or write to a hardcoded home dir, break on deploy.

- Jib already produces images that tolerate this (non-root, files readable by the root *group*). That's a big reason we picked it.
- For the Postgres container, use an image that handles arbitrary UID, or run it via an OpenShift template/operator (Phase 4) rather than the vanilla `postgres:16` image, which expects to be root. The community **`bitnami/postgresql`** image or Red Hat's `registry.redhat.io/rhel9/postgresql-16` image handle this better.

🎯 **Milestone 4:** Your app runs as a container locally, configured entirely through env vars.

---

## Phase 4 — Deploy to OpenShift, by hand first

### 4.1 Get a cluster — use the Developer Sandbox

**Recommended:** Red Hat **Developer Sandbox for OpenShift** — free, hosted, no install, ready in minutes. Sign up with a free Red Hat account, then the web console hands you an `oc login ...` command.

> **Why not local CRC on WSL?** OpenShift Local (CRC) wants ~9 GB+ RAM and nested virtualization, which is painful under WSL2. The Sandbox sidesteps all of that. Use CRC later only if you specifically need a fully local cluster.

```bash
oc login --token=sha256~... --server=https://api.<sandbox>.openshiftapps.com:6443
oc project           # shows your assigned project/namespace
```

### 4.2 Deploy Postgres into the cluster

In the Sandbox, the easiest route is the web console's **Developer Catalog → PostgreSQL** template, or Helm:

```bash
# example via Helm (Bitnami chart handles the arbitrary-UID requirement)
helm install widgetdb oci://registry-1.docker.io/bitnamicharts/postgresql \
  --set auth.username=app --set auth.password=app --set auth.database=widgets
```

This creates a Service (e.g. `widgetdb-postgresql`) your app reaches by DNS name inside the cluster.

### 4.3 Deploy the app and expose it

```bash
# build from source in-cluster, or point at an image you pushed to quay.io
oc new-app --name=widget-api <your-quay-image-or-git-repo>

# inject DB config (these become env vars in the pod)
oc set env deployment/widget-api \
  SPRING_DATASOURCE_URL=jdbc:postgresql://widgetdb-postgresql:5432/widgets \
  SPRING_DATASOURCE_USERNAME=app SPRING_DATASOURCE_PASSWORD=app

# expose to the outside world — this is OpenShift's Route (its ingress)
oc create route edge --service=widget-api
oc get route widget-api -o jsonpath='{.spec.host}'
```

### 4.4 curl the Route

```bash
HOST=$(oc get route widget-api -o jsonpath='{.spec.host}')
curl -s https://$HOST/widgets
curl -s -X POST https://$HOST/widgets -H 'Content-Type: application/json' -d '{"name":"from-openshift"}'
```

Also add **liveness/readiness probes** pointing at `/actuator/health` (`oc set probe ...`) so OpenShift knows when your pod is actually ready — the team will expect this.

🎯 **Milestone 5:** You curl your API over a real OpenShift Route. You've now *felt* Routes, Services, env-var config, and SCCs.

> **Concepts you just used:** Project (= namespace), Deployment → ReplicaSet → Pod, Service (stable in-cluster DNS), Route (external HTTPS), Secret/ConfigMap (config), probes (health). That's the OpenShift core.

---

## Phase 5 — Wrap it in IaC

Now make the deploy reproducible. For the dummy, Terraform with the `kubernetes` and `helm` providers is a clean, single-tool demo.

`main.tf` (sketch):

```hcl
terraform {
  required_providers {
    kubernetes = { source = "hashicorp/kubernetes" }
    helm       = { source = "hashicorp/helm" }
  }
}

provider "kubernetes" {
  host  = var.cluster_host
  token = var.cluster_token
}
provider "helm" {
  kubernetes { host = var.cluster_host; token = var.cluster_token }
}

# Postgres via Helm
resource "helm_release" "db" {
  name       = "widgetdb"
  repository = "oci://registry-1.docker.io/bitnamicharts"
  chart      = "postgresql"
  set { name = "auth.username" value = "app" }
  set { name = "auth.password" value = "app" }
  set { name = "auth.database" value = "widgets" }
}

# App Deployment, Service, Route, Secret via kubernetes_* / kubernetes_manifest resources
# (Route is an OpenShift CRD — use a kubernetes_manifest resource for it.)
```

```bash
terraform init
terraform plan
terraform apply
```

> **What to tell the team (the credibility move):** Terraform is excellent for **provisioning** (namespaces, operators, cloud resources, the cluster itself). For deploying the **app**, the OpenShift-native production pattern is **Helm/Kustomize + GitOps (Argo CD / OpenShift GitOps)** — Red Hat's own guidance is to avoid hand-managing raw YAML and let a templating tool deploy the same manifests across environments, with Git as the source of truth. So the mature framing is **"Terraform for infra, Helm + GitOps for the app."** Doing it in Terraform here is fine and good IaC practice; just know where the seam is.

🎯 **Milestone 6:** `terraform apply` recreates the whole stack from scratch.

---

## Phase 6 — Wire in Claude Code (your demo to the team)

Do this *alongside* the phases above, not at the end — the point is to show acceleration on a real stack. Mapping Anthropic's current Claude Code guidance to this project:

### Onboarding & exploration
In an unfamiliar Java codebase, ask Claude Code the questions you'd ask a senior engineer: *"How does config/logging work here? How do I add an endpoint? Walk me through the event flow."* This is an explicitly recommended onboarding workflow that cuts ramp-up time.

### CLAUDE.md (checked into the repo)
A short file Claude reads every session. Run `/init` to generate a starter, then prune hard — bloated CLAUDE.md files cause Claude to *ignore* instructions. A tailored starter for this stack:

```markdown
# Project: widget-api (Java 21 / Spring Boot 3.5 / Postgres / Kafka / OpenShift)

## Build & test
- Build + test: `mvn verify`
- Run locally: `docker compose up -d` then `mvn spring-boot:run`
- Integration tests use Testcontainers (real Postgres + Kafka); Docker must be running.

## Conventions
- Layering: Controller -> Service -> Repository. No business logic in controllers.
- Constructor injection only (no @Autowired field injection).
- Schema changes go in Flyway migrations (src/main/resources/db/migration), never ddl-auto.
- DTOs are Java records. Validate request bodies with jakarta.validation.

## Event-driven
- Kafka consumers MUST be idempotent (at-least-once delivery).
- New consumers follow the pattern in WidgetConsumer.java.

## OpenShift
- Images must run as an arbitrary non-root UID (do not assume root/fixed UID).
- Config comes from env vars / Secrets, never hardcoded.
```

### Skills (`.claude/skills/`) — your best team-wide artifact
Encode *repeatable* team patterns as `SKILL.md` files; Claude loads them on demand. Great candidates:
- `add-endpoint` — scaffold a controller→service→repository slice + a Testcontainers test in our style.
- `add-migration` — create the next `V_n__*.sql` Flyway file and a matching test.
- `add-consumer` — new idempotent `@KafkaListener` following `WidgetConsumer`.
- `openshift-deploy-check` — checklist: probes set, runs as non-root, config via env/Secret, Route created.

Example:

```markdown
---
name: add-endpoint
description: Scaffold a REST endpoint slice (controller, service, repository, DTO, Testcontainers test) following project conventions
---
When asked to add an endpoint for a resource:
1. Create the @Entity and a Flyway migration for its table.
2. Create a JpaRepository interface.
3. Create a @Service with constructor injection holding the business logic.
4. Create a @RestController under /<resource-plural>, request bodies as validated records.
5. Write a @Testcontainers integration test that exercises POST then GET.
6. Run `mvn verify` and fix failures before finishing.
```

### MCP servers (`claude mcp add`)
Connect a **Postgres MCP** so Claude can inspect schema and query data directly, and **GitHub** (or install the `gh` CLI — Claude knows how to use it for issues/PRs).

### Subagents (`.claude/agents/`)
A `security-reviewer` (reads code, flags SQL injection / secrets / authz issues) and a research subagent for codebase investigation — they run in isolated context so exploration doesn't clutter your main session.

### Hooks (`.claude/settings.json`)
Deterministic guarantees, unlike advisory CLAUDE.md rules. Useful ones: run `mvn verify` (or at least compile) after edits; block writes to `db/migration` for already-applied versions. Ask Claude to write the hook for you.

### Plugins
Install a **code-intelligence plugin** — specifically recommended for typed languages like Java; gives Claude precise symbol navigation and post-edit error detection.

### Workflow discipline (matters for the demo)
- Use **plan mode** (explore → plan → code) when touching unfamiliar code; skip it for one-line changes.
- `/clear` between unrelated tasks so context doesn't degrade.
- Always give Claude a way to **verify** (the Testcontainers suite is exactly this) — the single highest-leverage habit.
- Try the **Writer/Reviewer** pattern: one session implements, a fresh session reviews (clean context = better review).

---

## Definition of done (the whole dummy)

1. `git clone` → `docker compose up -d` → `mvn verify` is green on a fresh machine.
2. `mvn spring-boot:run`, and `curl localhost:8080/widgets` works.
3. POST publishes an event; a consumer persists it; an async test proves it.
4. `mvn compile jib:dockerBuild` produces an image that runs as non-root.
5. `terraform apply` stands up Postgres + app + Route on the Sandbox; you curl the Route.
6. Repo has a pruned `CLAUDE.md`, at least one Skill, and one hook — and you can demo Claude Code scaffolding a new endpoint slice end-to-end.

---

## Questions to ask your lead before/while building (these de-risk the real project)

- Which **Java** and **Spring Boot** versions does the real codebase use? (Match them.)
- **Maven or Gradle?** **Lombok** in use?
- Event backbone: **Kafka/AMQ Streams**, ActiveMQ, or RabbitMQ? Any **outbox/CQRS** patterns already established?
- Migrations: **Flyway or Liquibase?**
- App deploy: raw `oc`/templates, **Helm**, **Kustomize**, or **GitOps/Argo CD**? Is **Terraform vs OpenTofu** standardized?
- Image build: **S2I**, **Jib**, **Buildpacks**, or Dockerfiles? Target registry (**quay.io**, internal)?
- Any existing **CLAUDE.md / skills / MCP** setup, or are you greenfielding the AI tooling? (This is your mandate.)