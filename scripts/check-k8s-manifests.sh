#!/usr/bin/env bash
# Renders the Kubernetes manifests (ADR-0027) and checks them against the schemas in infra/k8s/schemas; unknown fields
# are errors. Both containers run without a network, so the check cannot start to depend on a download again: a schema
# that is not in the repository fails it. The version is that of kind's node image.
set -euo pipefail
cd "$(dirname "$0")/.."

readonly KUBECTL_IMAGE=registry.k8s.io/kubectl:v1.36.1
readonly KUBECONFORM_IMAGE=ghcr.io/yannh/kubeconform:v0.8.0
readonly KUSTOMIZATIONS=(base base/kafka overlays/kind/infrastructure overlays/kind)

version="$(sed -n 's/.*kindest\/node:v\([0-9.]*\)@.*/\1/p' infra/k8s/kind/cluster.yaml)"
if [[ -z "$version" ]]; then
  echo "infra/k8s/kind/cluster.yaml names no kindest/node version" >&2
  exit 1
fi

for kustomization in "${KUSTOMIZATIONS[@]}"; do
  echo "$kustomization (Kubernetes $version)"
  docker run --rm --network none -v "$PWD/infra/k8s:/k8s:ro" "$KUBECTL_IMAGE" kustomize "/k8s/$kustomization" \
    | docker run --rm -i --network none -v "$PWD/infra/k8s/schemas:/schemas:ro" "$KUBECONFORM_IMAGE" \
      -strict -summary -kubernetes-version "$version" \
      -schema-location '/schemas/{{ .NormalizedKubernetesVersion }}/{{ .ResourceKind }}{{ .KindSuffix }}.json' -
done
