# ADR-0027: Kubernetes manifests with Kustomize, run locally on kind

- **Status:** Accepted
- **Date:** 2026-12-13

## Context

The services run in docker compose (ADR-0024), where networks decide who reaches whom (ADR-0015) and each container
gets only its own secrets. A bank's platform is more likely Kubernetes, so the project ships manifests for it. The
week 6 plan decided (K13) that the services and their infrastructure run in a kind overlay, that CI checks the
manifests against the Kubernetes schemas only, and that the cluster runs locally.

## Decision

**Layout.** `infra/k8s/` with Kustomize, which `kubectl` contains (no other tool):

- `base/`: the six services (account, transfer, audit, notification, open-banking, gateway), each a Deployment, a
  Service and a generated ConfigMap with the settings compose gives it, plus the network policies. The base expects,
  in its namespace, PostgreSQL at `postgres:5432` with the five databases, Kafka at `kafka:19093` (SASL_SSL), Redis at
  `redis:6379` (TLS) and Keycloak at `keycloak:8080`, and the Secrets each service names: `<service>-env` with its
  passwords and keys, and its certificates (`account-service-tls`, `transfer-service-tls` or `service-ca`). No file in
  the repository holds a Secret.
- `base/kafka/`: Kafka as a StatefulSet with a volume claim, its topics and users job and its network policy (amendment
  below). Apart from the services' base, so an environment with a managed Kafka leaves it out.
- `overlays/kind/`: the base plus `infrastructure/` (PostgreSQL, the databases job, Redis, Kafka, the topics and
  users job, Keycloak with the realm, Prometheus), the image tags, Keycloak's address as the tokens' issuer, and the
  gateway on a node port. The images are the ones compose builds (`corebank-lite/<name>:local`).
- `kind/cluster.yaml`: one node, its image pinned (Kubernetes 1.37), the gateway's and Keycloak's node ports published
  on the host's loopback interface at 8083 and 8180, as in compose, so the same URLs, tokens and issuer work.

`scripts/kind-up.sh` creates the cluster unless it exists, builds the images with compose and loads them into the
node, creates the development certificates as certs-init does (same script, same CA), creates the Secrets from `.env`
through `kubectl --from-env-file` reading a process substitution (no secret in a file or on a command line), applies
the infrastructure and waits for it, then the services and waits for them. Each built image is loaded under a tag
taken from its id (built without attestations, whose build time would change the id on every build), so a pod
restarts when its image changed and only then: a second run with nothing changed changes no workload. The two jobs
start only once the servers they set up have rolled out, and are recreated on every run: a Job cannot be changed, and
their scripts are idempotent. A changed `.env` needs `kubectl -n corebank rollout restart deployment`
after the script has run again; Kafka's and PostgreSQL's administrators keep their passwords in their storage.

**Every pod meets the restricted Pod Security Standard**, enforced on the namespace `corebank`: not root, no privilege
escalation, all capabilities dropped, the runtime's seccomp profile, no service account token, no service links (they
would set variables such as `REDIS_PORT=tcp://...` that the services read as settings). The services' root file system
is read-only, with an emptyDir on `/tmp`; they run as the image's user 10001 in group 0, and their certificates are
mounted with mode 0440, owned by root and readable by group 0, as in compose: any other user in group 0 works too.
The infrastructure runs as each image's own user; Redis's start script used to need root to hand its files to Redis's
user and is now also started as that user (it changes the owners only when it runs as root, as in compose). Kafka's
scripts are told to write their logs under `/tmp` (`LOG_DIR`), since its root file system is read-only too.

**Kafka on a restarted container.** The broker's start script formatted its storage with a new random cluster id on
every start. A new container has no storage, but a restarted one (a container restarted by Kubernetes, and in compose
`docker compose stop` then `up`) keeps it, and Kafka refused it ("Invalid cluster.id"): on main, a stopped compose
stack came back without Kafka. Found on kind, reproduced with main's script, fixed: the script reuses the cluster id
of existing storage. `scripts/compose-smoke.sh` now stops Kafka and starts the same container again.

**Probes** use the management port's health groups (ADR-0018): a startup probe on liveness gives a first start with
migrations five minutes, then liveness and readiness. Requests and limits: 100m CPU and 384 MiB requested, 2 CPUs and
768 MiB at most per service (the JVM takes 75 % of the limit as heap); enough for the whole system on a 7.7 GB Docker
VM, where kind shares memory with everything else.

**Network policies**, the compose networks made explicit:

| To | From |
|---|---|
| gateway 8083 | anywhere (the single entry point) |
| account/transfer/audit/open-banking HTTP APIs | the gateway |
| account-service gRPC 9090 | transfer-service, open-banking-service |
| transfer-service gRPC 9091 | open-banking-service |
| management ports 8090-8095 | Prometheus |
| PostgreSQL | the five services with a database, the databases job |
| Redis | transfer-service, the gateway |
| Kafka | the services that publish or consume, the topics job, Kafka itself |
| Keycloak 8080 | anywhere (logins and the services' key fetches) |

Everything else is denied in both directions; egress is allowed only to the namespace's own pods and to the cluster's
DNS, like compose's internal backend network, which has no route out (since 2026-12-25 itgc-controls may also reach
every public address over HTTPS, for GitHub's API; a NetworkPolicy cannot name `api.github.com`, a known limit,
ADR-0033). The kubelet's probes come from the node and are
not filtered. Checked on kind (v0.33, whose kindnet enforces network policies) from inside the pods: each
allowed path connects (8), and 13 forbidden ones (a service's API from another service, a management port from the
gateway, the gRPC APIs from other services, PostgreSQL, Redis and Kafka from the gateway or a service that is not
their client, and the internet) do not. The tokens and TLS still decide what a caller may do: the policies only
remove whole paths.

**CI** renders the base, the infrastructure and the kind overlay with `kubectl kustomize` (the `registry.k8s.io/kubectl`
image) and checks them with kubeconform against the schemas of Kubernetes 1.37, unknown fields included
(`scripts/check-k8s-manifests.sh`). The schemas are in the repository (`infra/k8s/schemas`): kubeconform downloads them on
each run otherwise, and a failed download turned the check red twice on 25 December 2026. The cluster itself is not
started in CI: it needs about five minutes and 4 GB more, and the end-to-end tests (Testcontainers) and the compose
smoke test already run the same images.

## Consequences

- One more way to run the system, local only: compose stays the main one, and the end-to-end tests do not use kind.
  `kind delete cluster --name corebank-lite` removes everything, the databases included.
- The services' settings now live in two places, `docker-compose.yml` and the ConfigMaps; a setting added to one is
  added to the other (reviewed per PR, no check yet).
- A real environment adds an overlay with its own infrastructure, certificates (cert-manager or a mesh) and Secrets
  (an external secret store), and an egress policy for infrastructure outside the namespace.

## Known limits

- Kubernetes stops pods in no order, and Kafka should stop after aml-monitor (ADR-0028). `scripts/kind-up.sh` stops
  detection before it changes Kafka; a pod that is evicted or a node that restarts asks nobody (KAFKA-20734).
- No Jaeger, Grafana, panel or blackbox exporter on kind: no span is sampled (trace ids still reach the logs),
  Prometheus has no alert rules, and the panel runs in compose only.
- Kafka and PostgreSQL keep their data on volumes of kind's local storage, which go with the cluster.
- One replica of each service; no PodDisruptionBudget, HorizontalPodAutoscaler or Ingress.
- The gateway sees the node's address as every client's, so its per-address rate limit (ADR-0015) is shared by all
  clients on kind.
- kind and compose publish the same host ports, so only one of them runs at a time.

## Amendment: Kafka on a volume of its own (2026-12-24)

ADR-0025 says why Kafka's data must outlive its container. Here that is a StatefulSet with a `volumeClaimTemplate` in
`base/kafka`, backed on kind by its local storage provider.

- **Mounted exactly at `/var/lib/kafka/data`,** where the image declares a volume: containerd would lay an empty
  anonymous volume over a mount further up. `subPath` keeps a file system's `lost+found` out of Kafka's directory.
- **Kafka is among its own clients** in the network policy: the broker reaches itself through the Service, to write a
  transaction's markers for example.
- **`scripts/kind-up.sh` scales aml-monitor to 0** before it applies the infrastructure and deletes the Deployment an
  older cluster runs Kafka as. Applying the services starts aml-monitor again.

**One exception to "the cluster runs only locally" (K13).** The CI job "Kafka's volume on kind" runs
`scripts/kind-kafka-storage.sh`: a cluster of its own with Kafka alone, whose pod is replaced twice, the second time with
a new admin password. Cluster id, topics' ends, offsets, users and rights must be the same without `kafka-init`, and
every committed event readable. Rendering the manifests cannot show that. The whole system still runs on kind only
locally.
