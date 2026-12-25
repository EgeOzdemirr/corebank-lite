# Kubernetes schemas

JSON Schemas of the kinds the manifests use, for `scripts/check-k8s-manifests.sh` (ADR-0027). They are here so that the
check needs no download: unchanged copies from <https://github.com/yannh/kubernetes-json-schema> (Apache License 2.0),
folder `v1.37.0-standalone-strict`, revision `14355cdd490a43d21e05985668815a36a6f97da6`.

A new kind of resource, or a new Kubernetes version in `infra/k8s/kind/cluster.yaml`, fails the check until its schemas
are here. Copy them from the same repository into the folder of the version and name the revision above.
