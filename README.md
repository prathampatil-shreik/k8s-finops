# k8s-finops

**Assignment SG/PA/DO-36 — Kubernetes Capacity, Autoscaling and FinOps**

A complete five-stage Kubernetes platform engineering project demonstrating HPA on custom metrics, KEDA event-driven scaling, VPA right-sizing, and OpenCost FinOps showback on a local Kind cluster.

---

## Table of Contents

- [Project Overview](#project-overview)
- [Architecture](#architecture)
- [Prerequisites](#prerequisites)
- [Repository Structure](#repository-structure)
- [Pinned Versions](#pinned-versions)
- [Stage Summary](#stage-summary)
- [Quick Start — Access Running Services](#quick-start--access-running-services)
- [Stage 1 — Cluster and Application Setup](#stage-1--cluster-and-application-setup)
- [Stage 2 — HPA on Custom Metrics](#stage-2--hpa-on-custom-metrics)
- [Stage 3 — KEDA Event-Driven Scaling](#stage-3--keda-event-driven-scaling)
- [Stage 4 — VPA Right-Sizing and Resilience](#stage-4--vpa-right-sizing-and-resilience)
- [Stage 5 — FinOps Showback with OpenCost](#stage-5--finops-showback-with-opencost)
- [Grafana Dashboard](#grafana-dashboard)
- [FinOps Cost Baseline](#finops-cost-baseline)
- [Cluster Recreation](#cluster-recreation)
- [Development Workflow](#development-workflow)
- [Troubleshooting](#troubleshooting)

---

## Project Overview

This project builds a production-representative Kubernetes environment on a local Kind cluster and progressively adds:

| Stage | Focus |
|-------|-------|
| 1 | Kind cluster, Java Spring Boot API + worker, Redis, Prometheus, Grafana |
| 2 | HPA scaling on custom Prometheus metrics (RPS and p95 latency) |
| 3 | KEDA queue-based scaling with Redis, scale-to-zero |
| 4 | VPA recommendations, PodDisruptionBudgets, PriorityClasses, topology spread |
| 5 | OpenCost cost allocation, FinOps dashboard, savings report |

All infrastructure is defined as code. No manual kubectl edits are required after initial setup.

---

## Architecture

```
┌─────────────────────────────────────────────────────────────┐
│  Kind Cluster: k8s-finops  (1 control-plane + 3 workers)    │
│                                                             │
│  namespace: finops                                          │
│  ┌──────────┐   ┌──────────┐   ┌──────────┐   ┌────────┐  │
│  │  Nginx   │──▶│  Spring  │──▶│  Spring  │──▶│ Redis  │  │
│  │ Frontend │   │ Boot API │   │  Worker  │   │ Queue  │  │
│  └──────────┘   └──────────┘   └──────────┘   └────────┘  │
│       │              │               │                      │
│       │         api-hpa (HPA)  worker-scaledobject (KEDA)  │
│       │         custom metrics  Redis list length           │
│                                                             │
│  namespace: monitoring                                      │
│  ┌────────────┐  ┌─────────┐  ┌──────────────────────┐    │
│  │ Prometheus │  │ Grafana │  │  Prometheus Adapter   │    │
│  └────────────┘  └─────────┘  └──────────────────────┘    │
│                                                             │
│  namespace: keda       namespace: opencost                  │
│  ┌──────────┐          ┌─────────────────────────────┐     │
│  │   KEDA   │          │  OpenCost (cost allocation) │     │
│  └──────────┘          └─────────────────────────────┘     │
│                                                             │
│  kube-system: Metrics Server, VPA                          │
└─────────────────────────────────────────────────────────────┘
```

**Data flow:**
- Frontend → API (HTTP) → Redis (task queue) → Worker (task processing)
- Prometheus scrapes API and worker via ServiceMonitor every 15s
- Prometheus Adapter exposes `http_requests_per_second` and `http_request_duration_p95` to the HPA
- KEDA polls `tasks:queue` Redis list length every 10s to scale workers 0–10
- VPA observes API and worker in `Off` mode (recommendations only, no evictions)
- OpenCost reads Prometheus metrics to calculate per-namespace cost allocation

---

## Prerequisites

| Tool | Version | Purpose |
|------|---------|---------|
| Docker Desktop | Latest | Container runtime for Kind |
| Kind | v0.33.0 | Local Kubernetes cluster |
| kubectl | v1.36.1+ | Cluster management |
| Helm | v3.17.3+ | Chart installation |
| Java | 21 | Application build |
| Maven | 3.9.11 | Application build |
| PowerShell | 5.1 | Scripts and port-forwarding |

---

## Repository Structure

```
k8s-finops/
├── app/
│   ├── api/                    # Spring Boot REST API (Java 21)
│   ├── worker/                 # Spring Boot queue worker (Java 21)
│   └── frontend/               # Nginx static frontend
├── charts/
│   ├── kube-prometheus-stack-94.5.0.tgz   # Pinned monitoring chart
│   ├── monitoring-values.yaml             # Prometheus + Grafana config
│   ├── metrics-server-values.yaml         # Metrics Server config
│   └── opencost-values.yaml               # OpenCost config
├── config/
│   └── kind-config.yaml        # Kind cluster definition (1 CP + 3 workers)
├── evidence/
│   ├── stage-1/                # Cluster and app setup evidence
│   ├── stage-2/                # HPA scaling evidence
│   ├── stage-3/                # KEDA scaling evidence
│   ├── stage-4/                # VPA and resilience evidence
│   └── stage-5/                # FinOps and OpenCost evidence
├── grafana/
│   └── dashboards/
│       └── kubernetes-finops-dashboard.json   # FinOps Grafana dashboard
├── helm/
│   └── prometheus-adapter-values.yaml     # Custom metric rules
├── loadtests/
│   ├── stage-2-ramp-spike.js   # k6 load test script
│   └── steady-load.ps1         # PowerShell steady load script
├── manifests/
│   ├── base/                   # Base Kubernetes manifests
│   ├── finops/
│   │   └── workload-labels.yaml           # Stage 5 FinOps labels
│   ├── hpa/                    # HPA manifests
│   ├── keda/
│   │   └── redis-scaledobject.yaml        # KEDA ScaledObject
│   ├── resilience/
│   │   ├── pdbs.yaml                      # PodDisruptionBudgets
│   │   ├── priority-classes.yaml          # PriorityClasses
│   │   └── stage-4-patches.yaml           # Resource right-sizing patches
│   ├── vpa/
│   │   ├── api-vpa.yaml                   # API VPA (Off mode)
│   │   └── worker-vpa.yaml                # Worker VPA (Off mode)
│   ├── stage-1-app.yaml        # Redis, API, worker, frontend deployments
│   ├── stage-1-servicemonitor.yaml        # Prometheus ServiceMonitor
│   └── stage-2-hpa.yaml        # HPA definition
├── monitoring/
│   └── opencost-servicemonitor.yaml       # OpenCost Prometheus scraping
├── reports/
│   └── stage-5-finops-savings-report.md   # FinOps savings report
├── scripts/
│   └── recreate-cluster.ps1    # One-command cluster recreation
├── Makefile                    # Docker Compose dev workflow
└── docker-compose.yml          # Local dev stack
```

---

## Pinned Versions

| Component | Chart Version | App Version |
|-----------|--------------|-------------|
| kube-prometheus-stack | 94.5.0 | Prometheus v3.x / Grafana 11.x |
| metrics-server | 3.12.2 | v0.7.x |
| prometheus-adapter | 4.11.0 | v0.12.x |
| keda | 2.17.1 | v2.17.x |
| vertical-pod-autoscaler | 1.8.1 | v1.x |
| opencost | 2.5.36 | 1.121.5 |

---

## Stage Summary

### Stage 1 — Cluster and Application Setup

- Kind cluster with 1 control-plane and 3 worker nodes
- Java 21 Spring Boot API exposing `/tasks`, `/actuator/health`, `/actuator/prometheus`
- Java 21 Spring Boot worker consuming from Redis `tasks:queue`
- Redis with 1Gi PersistentVolumeClaim
- Nginx frontend proxying to the API
- kube-prometheus-stack deployed with custom resource limits
- ServiceMonitor scraping API and worker every 15s

**Key manifests:** `manifests/stage-1-app.yaml`, `manifests/stage-1-servicemonitor.yaml`

### Stage 2 — HPA on Custom Metrics

- Prometheus Adapter configured with two custom metric rules:
  - `http_requests_per_second` — rate of HTTP requests per pod
  - `http_request_duration_p95` — 95th percentile latency per pod
- HPA `api-hpa` scales the API between 1 and 6 replicas
- Scale-up target: 5 RPS or 250ms p95 latency per pod
- Scale-down stabilization: 300s window, 25% per minute
- Load tested with k6 ramp-spike profile; HPA scaling verified

**Key manifests:** `manifests/stage-2-hpa.yaml`, `helm/prometheus-adapter-values.yaml`

### Stage 3 — KEDA Event-Driven Scaling

- KEDA `worker-scaledobject` scales workers based on `tasks:queue` Redis list length
- 1 replica per 10 queued tasks, min 0, max 10
- Scale-to-zero verified: workers terminate when queue is empty
- Fallback: hold at 2 replicas if Redis is unreachable for 3 consecutive polls
- 26,563 tasks processed successfully during Stage 3 verification

**Key manifests:** `manifests/keda/redis-scaledobject.yaml`

> No worker HPA exists. Worker replica count is owned exclusively by KEDA.

### Stage 4 — VPA Right-Sizing and Resilience

- VPA installed in `Off` mode (recommendations only, no automatic evictions)
- API VPA: `controlledValues: RequestsOnly`, min 50m/200Mi, max 2000m/1500Mi
- Worker VPA: same policy; VPA recommended raising CPU request from 100m to 800m
- Worker CPU request right-sized to 800m, limit raised to 1500m
- PriorityClasses: `finops-critical` (Redis), `finops-high` (API), `finops-standard` (worker), `finops-low` (frontend)
- PodDisruptionBudgets: `minAvailable: 1` for API, frontend, Redis (no PDB for worker — allows scale-to-zero)
- Topology spread constraints on API and worker (`ScheduleAnyway`, `maxSkew: 1`)
- Node drain resilience test completed; SLO verification passed

**Key manifests:** `manifests/vpa/`, `manifests/resilience/`

### Stage 5 — FinOps Showback with OpenCost

- Workload labels applied: `team: platform`, `environment: development`, `app.kubernetes.io/name`
- OpenCost 1.121.5 installed in `opencost` namespace, connected to existing Prometheus
- Custom pricing: $0.04/core-hr CPU, $0.005/GB-hr RAM, $0.0001/GB-hr storage
- Cost allocation verified via OpenCost API (`/allocation/compute?window=1d`)
- Grafana FinOps dashboard with 13 panels covering cost, efficiency, and utilization
- One-page savings report with three recommendations

**Key files:** `charts/opencost-values.yaml`, `monitoring/opencost-servicemonitor.yaml`, `grafana/dashboards/kubernetes-finops-dashboard.json`, `reports/stage-5-finops-savings-report.md`

---

## Quick Start — Access Running Services

Run each command in a separate PowerShell window. The cluster must be running (`kind get clusters` should show `k8s-finops`).

**Grafana** (FinOps dashboard, monitoring):
```powershell
kubectl port-forward -n monitoring svc/monitoring-grafana 13000:80
# Open: http://localhost:13000
# Username: admin
# Password: kubectl get secret -n monitoring monitoring-grafana -o jsonpath="{.data.admin-password}" | powershell -Command "$input | ForEach-Object { [System.Text.Encoding]::UTF8.GetString([System.Convert]::FromBase64String($_)) }"
```

**Prometheus**:
```powershell
kubectl port-forward -n monitoring svc/monitoring-kube-prometheus-prometheus 19090:9090
# Open: http://localhost:19090
```

**OpenCost UI**:
```powershell
kubectl port-forward -n opencost svc/opencost 9090:9090
# Open: http://localhost:9090
```

**OpenCost API**:
```powershell
kubectl port-forward -n opencost svc/opencost 29003:9003
# Namespace cost: http://localhost:29003/allocation/compute?window=1d&aggregate=namespace
# Workload cost:  http://localhost:29003/allocation/compute?window=1d&aggregate=deployment
# Team cost:      http://localhost:29003/allocation/compute?window=1d&aggregate=label:team
```

**Application API**:
```powershell
kubectl port-forward -n finops svc/api 18080:8080
# Health:  http://localhost:18080/actuator/health
# Metrics: http://localhost:18080/actuator/prometheus
# Tasks:   http://localhost:18080/tasks
```

**Application Frontend**:
```powershell
kubectl port-forward -n finops svc/frontend 8888:80
# Open: http://localhost:8888
```

---

## Stage 1 — Cluster and Application Setup

### Create the cluster

```powershell
kind create cluster --name k8s-finops --config config\kind-config.yaml
kubectl config use-context kind-k8s-finops
```

### Build and load application images

```powershell
# Build Java applications
cd app\api    && mvn package -DskipTests && cd ..\..
cd app\worker && mvn package -DskipTests && cd ..\..

# Build Docker images
docker build -t k8s-finops-api:latest     app\api
docker build -t k8s-finops-worker:latest  app\worker
docker build -t k8s-finops-frontend:latest app\frontend

# Load into Kind
kind load docker-image k8s-finops-api:latest     --name k8s-finops
kind load docker-image k8s-finops-worker:latest  --name k8s-finops
kind load docker-image k8s-finops-frontend:latest --name k8s-finops
```

### Deploy monitoring stack

```powershell
kubectl create namespace monitoring
helm upgrade --install monitoring charts\kube-prometheus-stack-94.5.0.tgz `
  --namespace monitoring --values charts\monitoring-values.yaml --wait
```

### Deploy Metrics Server

```powershell
helm repo add metrics-server https://kubernetes-sigs.github.io/metrics-server/
helm upgrade --install metrics-server metrics-server/metrics-server `
  --namespace kube-system --version 3.12.2 --values charts\metrics-server-values.yaml --wait
```

### Deploy application

```powershell
kubectl create namespace finops
kubectl apply -f manifests\stage-1-app.yaml
kubectl apply -f manifests\stage-1-servicemonitor.yaml
```

---

## Stage 2 — HPA on Custom Metrics

### Install Prometheus Adapter

```powershell
helm repo add prometheus-community https://prometheus-community.github.io/helm-charts
helm upgrade --install prometheus-adapter prometheus-community/prometheus-adapter `
  --namespace monitoring --version 4.11.0 --values helm\prometheus-adapter-values.yaml --wait
```

### Apply HPA

```powershell
kubectl apply -f manifests\stage-2-hpa.yaml
kubectl get hpa api-hpa -n finops
```

### Verify custom metrics are available

```powershell
kubectl get --raw "/apis/custom.metrics.k8s.io/v1beta1" | ConvertFrom-Json | Select-Object -ExpandProperty resources
```

### Run load test

```powershell
# Steady load via PowerShell
.\loadtests\steady-load.ps1

# Or k6 ramp-spike (requires k6 installed)
k6 run loadtests\stage-2-ramp-spike.js
```

---

## Stage 3 — KEDA Event-Driven Scaling

### Install KEDA

```powershell
helm repo add kedacore https://kedacore.github.io/charts
helm upgrade --install keda kedacore/keda `
  --namespace keda --create-namespace --version 2.17.1 --wait
```

### Apply ScaledObject

```powershell
kubectl apply -f manifests\keda\redis-scaledobject.yaml
kubectl get scaledobject worker-scaledobject -n finops
```

### Test scale-to-zero

```powershell
# Verify queue is empty and workers are at 0
kubectl get deployment worker -n finops
kubectl exec -n finops deploy/redis -- redis-cli llen tasks:queue

# Push tasks to trigger scale-up
kubectl exec -n finops deploy/redis -- redis-cli rpush tasks:queue task1 task2 task3
kubectl get pods -n finops -w
```

---

## Stage 4 — VPA Right-Sizing and Resilience

### Install VPA

```powershell
helm repo add cowboysysop https://cowboysysop.github.io/charts/
helm upgrade --install vpa cowboysysop/vertical-pod-autoscaler `
  --namespace kube-system --version 1.8.1 --wait
```

### Apply VPA, PriorityClasses, PDBs, and patches

```powershell
kubectl apply -f manifests\vpa\api-vpa.yaml
kubectl apply -f manifests\vpa\worker-vpa.yaml
kubectl apply -f manifests\resilience\priority-classes.yaml
kubectl apply -f manifests\resilience\pdbs.yaml
kubectl apply -f manifests\resilience\stage-4-patches.yaml
```

### Check VPA recommendations

```powershell
kubectl get vpa -n finops -o yaml
```

---

## Stage 5 — FinOps Showback with OpenCost

### Apply workload labels

```powershell
kubectl patch deployment api      -n finops --type=merge -p '{"spec":{"template":{"metadata":{"labels":{"team":"platform","environment":"development","app.kubernetes.io/name":"api"}}}}}'
kubectl patch deployment worker   -n finops --type=merge -p '{"spec":{"template":{"metadata":{"labels":{"team":"platform","environment":"development","app.kubernetes.io/name":"worker"}}}}}'
kubectl patch deployment frontend -n finops --type=merge -p '{"spec":{"template":{"metadata":{"labels":{"team":"platform","environment":"development","app.kubernetes.io/name":"frontend"}}}}}'
kubectl patch deployment redis    -n finops --type=merge -p '{"spec":{"template":{"metadata":{"labels":{"team":"platform","environment":"development","app.kubernetes.io/name":"redis"}}}}}'
```

### Install OpenCost

```powershell
helm repo add opencost https://opencost.github.io/opencost-helm-chart
kubectl create namespace opencost
helm upgrade --install opencost opencost/opencost `
  --namespace opencost --version 2.5.36 --values charts\opencost-values.yaml --wait
kubectl apply -f monitoring\opencost-servicemonitor.yaml
```

### Verify OpenCost is working

```powershell
kubectl get pods -n opencost
# Expected: opencost-<hash>   2/2   Running

# Port-forward and query
kubectl port-forward -n opencost svc/opencost 29003:9003
curl http://localhost:29003/allocation/compute?window=1d^&aggregate=namespace
```

### Import Grafana dashboard

After starting the Grafana port-forward on port 13000:

```powershell
$pass = kubectl get secret -n monitoring monitoring-grafana -o jsonpath="{.data.admin-password}" |
  powershell -Command '$input | ForEach-Object { [System.Text.Encoding]::UTF8.GetString([System.Convert]::FromBase64String($_)) }'

$b64 = [Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes("admin:$pass"))
$dashboard = Get-Content 'grafana\dashboards\kubernetes-finops-dashboard.json' -Raw -Encoding UTF8
$wrapper = '{"dashboard":' + $dashboard + ',"overwrite":true,"folderId":0}'
[System.IO.File]::WriteAllText('grafana\dashboards\import-payload.json', $wrapper, [System.Text.Encoding]::UTF8)
curl.exe -s -X POST http://localhost:13000/api/dashboards/db `
  -H "Content-Type: application/json" `
  -H "Authorization: Basic $b64" `
  --data-binary "@grafana\dashboards\import-payload.json"
```

---

## Grafana Dashboard

**Dashboard:** `Kubernetes FinOps - Cost and Resource Efficiency`
**UID:** `k8s-finops-stage5`
**File:** `grafana/dashboards/kubernetes-finops-dashboard.json`

| Panel | Type | Description |
|-------|------|-------------|
| finops - Total Cost 24h | Stat | CPU + RAM + PV cost for finops namespace |
| finops - CPU Cost 24h | Stat | CPU allocation cost |
| finops - Memory Cost 24h | Stat | RAM allocation cost |
| finops - Storage (PV) Cost 24h | Stat | PersistentVolume cost |
| finops - CPU Efficiency | Gauge | CPU usage / CPU requested |
| finops - Memory Efficiency | Gauge | Memory working set / Memory requested |
| CPU Usage vs Requested | Timeseries | Per-container usage vs request over time |
| Memory Usage vs Requested | Timeseries | Per-container memory over time |
| Cost by Namespace | Bar gauge | All namespaces cost comparison |
| Worker Replica Count | Timeseries | KEDA scale-to-zero visibility |
| CPU Throttling Rate | Timeseries | CFS throttling per container |
| API Request Rate | Timeseries | RPS driving HPA decisions |
| OpenCost Measured Allocation | Text | Actual API results table |

All panels use the existing Prometheus datasource (UID: `prometheus`). No separate OpenCost datasource is required.

---

## FinOps Cost Baseline

Measured by OpenCost 1.121.5, window: 2026-12-17T00:00:00Z – 2026-12-18T00:00:00Z.

**Pricing assumptions (local Kind lab — not actual cloud billing):**
- CPU: $0.04 per core-hour
- RAM: $0.005 per GB-hour
- Storage: $0.0001 per GB-hour

| Namespace | CPU Req | CPU Used | CPU Cost | RAM Cost | PV Cost | Total | CPU Eff | RAM Eff |
|-----------|---------|----------|----------|----------|---------|-------|---------|---------|
| finops | 0.0998 | 0.00024 | $0.0958 | $0.0098 | $0.0002 | $0.1058 | 0.24% | 55.3% |
| monitoring | 0.5417 | 0.00639 | $0.0432 | $0.0104 | — | $0.0536 | 1.18% | 94.7% |
| keda | 0.2917 | 0.00070 | $0.0233 | $0.0028 | — | $0.0261 | 0.24% | 32.6% |
| kube-system | 1.4937 | 0.02529 | $0.1192 | $0.0176 | — | $0.1368 | 1.69% | 60.6% |
| opencost | 0.0647 | 0.00003 | $0.0621 | $0.0053 | $0.0003 | $0.0677 | 0.29% | 19.2% |

**Top 3 savings recommendations** (see `reports/stage-5-finops-savings-report.md` for full detail):

1. Reduce API CPU request 100m → 50m — estimated $1.44–$8.64/month
2. KEDA worker scale-to-zero (already live) — estimated $86.94/month vs always-on
3. Reduce monitoring stack CPU requests — estimated $5.76/month

> All figures are modeled estimates using local Kind lab pricing. No actual cloud billing exists.

---

## Cluster Recreation

The script `scripts/recreate-cluster.ps1` recreates the entire environment from scratch on a **new disposable cluster**.

**Do not run this against the existing `k8s-finops` cluster.** The script checks for an existing cluster and stops if one is found.

```powershell
# Check prerequisites only (no cluster created)
.\scripts\recreate-cluster.ps1 -CheckOnly

# Recreate on a disposable test cluster
.\scripts\recreate-cluster.ps1 -ClusterName k8s-finops-test
```

The script performs these steps in order:
1. Checks Docker, Kind, kubectl, Helm, Maven
2. Guards against overwriting an existing cluster
3. Creates Kind cluster from `config/kind-config.yaml`
4. Builds and loads application Docker images
5. Creates namespaces
6. Installs kube-prometheus-stack 94.5.0
7. Installs Metrics Server 3.12.2
8. Installs Prometheus Adapter 4.11.0
9. Installs KEDA 2.17.1
10. Installs VPA 1.8.1
11. Deploys application (Stage 1)
12. Applies HPA (Stage 2)
13. Applies KEDA ScaledObject (Stage 3)
14. Applies VPA, PriorityClasses, PDBs, patches (Stage 4)
15. Applies workload labels (Stage 5)
16. Installs OpenCost 2.5.36 (Stage 5)
17. Applies OpenCost ServiceMonitor
18. Waits for all components to be ready
19. Verifies HPA, KEDA, VPA
20. Prints access instructions

---

## Development Workflow

For local development without Kubernetes, use Docker Compose:

```bash
# Build and start all services
make up

# Tail logs
make logs

# Run unit tests
make test

# Run API tests only
make test-api

# Run worker tests only
make test-worker

# Build JARs without tests
make package

# Stop and clean up
make clean
```

---

## Troubleshooting

**HPA shows `<unknown>` for custom metrics:**
```powershell
kubectl get --raw "/apis/custom.metrics.k8s.io/v1beta1/namespaces/finops/pods/*/http_requests_per_second"
kubectl logs -n monitoring deploy/prometheus-adapter
```

**KEDA ScaledObject not scaling:**
```powershell
kubectl describe scaledobject worker-scaledobject -n finops
kubectl logs -n keda deploy/keda-operator
# Verify Redis is reachable from KEDA namespace
kubectl exec -n keda deploy/keda-operator -- nc -zv redis.finops.svc.cluster.local 6379
```

**OpenCost shows no data:**
```powershell
kubectl logs -n opencost deploy/opencost -c opencost
# Check Prometheus connectivity
kubectl exec -n opencost deploy/opencost -c opencost -- wget -qO- http://monitoring-kube-prometheus-prometheus.monitoring.svc:9090/-/healthy
```

**VPA recommendations not appearing:**
```powershell
kubectl get vpa -n finops
kubectl describe vpa api-vpa -n finops
# VPA needs ~24h of data for stable recommendations
```

**Worker pods not scaling to zero:**
```powershell
# Check queue length
kubectl exec -n finops deploy/redis -- redis-cli llen tasks:queue
# Check KEDA cooldown period (60s after queue empties)
kubectl get scaledobject worker-scaledobject -n finops -o jsonpath='{.spec.cooldownPeriod}'
```

**Port-forward conflicts:**
```powershell
# Find what is using a port
netstat -ano | findstr ":13000"
# Kill the process
taskkill /PID <pid> /F
```

---

## Evidence

Stage-by-stage evidence is stored under `evidence/`:

| Directory | Contents |
|-----------|----------|
| `evidence/stage-1/` | Cluster nodes, pod status, Prometheus targets |
| `evidence/stage-2/` | HPA description, custom metrics JSON, k6 results, scaling events |
| `evidence/stage-3/` | ScaledObject YAML, scale-to-zero logs, queue length screenshots |
| `evidence/stage-4/` | VPA recommendations, PDB/PriorityClass YAML, drain test output |
| `evidence/stage-5/` | Workload labels, OpenCost API responses, cost allocation JSON, Helm status |

---

*Project: SG/PA/DO-36 | Team: Platform | Environment: Development | Cluster: kind-k8s-finops*
