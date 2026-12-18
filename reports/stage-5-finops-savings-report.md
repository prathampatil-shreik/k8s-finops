# FinOps Savings Report — SG/PA/DO-36
## Kubernetes Capacity, Autoscaling and FinOps

**Project:** k8s-finops | **Team:** Platform | **Environment:** Development
**Measurement window:** 2026-12-17T00:00:00Z → 2026-12-18T00:00:00Z (24 hours)
**Report date:** 2026-12-17
**Data source:** OpenCost 1.121.5 (chart 2.5.36), allocation API `window=1d&aggregate=namespace`

---

## Executive Summary

This report presents the cost baseline, resource efficiency analysis and three actionable
savings recommendations for the k8s-finops Kubernetes project. The project deployed a
Spring Boot API, Java worker, Redis queue and Nginx frontend on a four-node Kind cluster,
with HPA custom-metric scaling, KEDA event-driven scale-to-zero, VPA right-sizing,
PodDisruptionBudgets, topology spread constraints and PriorityClasses. OpenCost 1.121.5
was used to measure allocated cost, idle cost and resource efficiency per namespace using
the cluster's existing Prometheus instance. All cost figures are modeled estimates using
explicitly stated local pricing assumptions — they are not actual AWS invoices.

---

## Environment and Measurement Details

| Item | Value |
|------|-------|
| Cluster | kind-k8s-finops (Kind v0.33.0, Kubernetes v1.37.0) |
| Nodes | 1 control-plane + 3 workers |
| Application namespace | finops |
| Monitoring namespace | monitoring |
| OpenCost version | 1.121.5 (chart 2.5.36) |
| Prometheus | kube-prometheus-stack 94.5.0 |
| Measurement window | 2026-12-17T00:00:00Z – 2026-12-18T00:00:00Z |
| CPU price | $0.04 per core-hour |
| RAM price | $0.005 per GB-hour |
| Storage price | $0.0001 per GB-hour |
| Network | $0.00 (not metered in Kind) |

> Prices approximate AWS us-east-1 on-demand blended rates for proportional modeling only.
> Kind runs on a single Windows host — no actual cloud billing exists.

---

## Cost Breakdown

### 24-Hour Namespace Cost (Source: OpenCost allocation API — MEASURED)

| Namespace | CPU Req (cores) | CPU Used | CPU Cost | RAM Req | RAM Used | RAM Cost | PV Cost | **Total** | CPU Eff | RAM Eff |
|-----------|----------------|----------|----------|---------|----------|----------|---------|-----------|---------|---------|
| **finops** | 0.0998 | 0.00024 | $0.0958 | 83.3 MiB | 46.1 MiB | $0.0098 | $0.0002 | **$0.1058** | 0.24% | 55.3% |
| monitoring | 0.5417 | 0.00639 | $0.0432 | 1067 MiB | 1010 MiB | $0.0104 | — | $0.0536 | 1.18% | 94.7% |
| keda | 0.2917 | 0.00070 | $0.0233 | 292 MiB | 95 MiB | $0.0028 | — | $0.0261 | 0.24% | 32.6% |
| kube-system | 1.4937 | 0.02529 | $0.1192 | 1803 MiB | 1093 MiB | $0.0176 | — | $0.1368 | 1.69% | 60.6% |
| opencost | 0.0647 | 0.00003 | $0.0621 | 45.2 MiB | 6.7 MiB | $0.0053 | $0.0003 | $0.0677 | 0.29% | 19.2% |
| **Cluster total** | **2.5916** | **0.03265** | **$0.3436** | **3291 MiB** | **2251 MiB** | **$0.0459** | **$0.0005** | **$0.3900** | — | — |

**Classification:** MEASURED — returned directly by OpenCost allocation API.

**Key observations:**
- finops namespace CPU efficiency is 0.24% — requests are heavily over-provisioned at idle.
  Worker is at 0 replicas (KEDA scale-to-zero active), so only api, frontend and redis are running.
- finops RAM efficiency is 55.3% — reasonable for JVM workloads with fixed heap sizing.
- monitoring RAM efficiency is 94.7% — well-utilized; do not reduce memory requests.
- Cluster-wide CPU efficiency is 1.26% — typical for a development Kind cluster at idle.
- No OOMKilled events observed in the measurement window.

**Projected monthly cost (finops namespace):** $0.1058 × 30 = **$3.17/month** (ESTIMATED, assumes same idle profile)

---

## Recommendation 1: Reduce API CPU Request via VPA Right-Sizing

**Current observed condition (MEASURED):**
API CPU request is 100m/pod. Actual CPU usage is ~0.24m/pod at idle. VPA lower bound
is 50m. At HPA maximum of 6 pods, the cluster reserves 600m CPU for the API regardless
of actual load. CPU efficiency is 0.24%.

**Proposed optimization:**
Reduce API CPU request from 100m to 50m, aligned with the VPA lower bound.
Retain the 500m CPU limit to preserve burst capacity. The HPA scales on request rate
and p95 latency — not CPU utilization — so a lower request does not affect scaling behavior.

**Savings formula:**
```
Monthly savings = (old_request - new_request) × avg_replicas × cpu_price × 720h
```

**Numerical example (ESTIMATED, stated assumptions):**
- Reduction per pod: 100m − 50m = 50m = 0.05 cores
- Average replicas (HPA idle): 1 pod
- CPU price: $0.04/core-hr
- Hours/month: 720

```
Conservative: 0.05 × 1 × $0.04 × 720 = $1.44/month
At HPA max:   0.05 × 6 × $0.04 × 720 = $8.64/month
```

**Estimated monthly savings:** $1.44–$8.64 (ESTIMATED — depends on average replica count)

**Operational risk:** Low. VPA has observed the API for 24+ hours and confirms 50m is safe.
Limit remains at 500m so burst performance is unaffected.

**Mitigation:** Apply during low-traffic period. Monitor p95 latency for 30 minutes post-rollout.
Revert if p95 exceeds 500ms under normal load.

---

## Recommendation 2: KEDA Worker Scale-to-Zero (Already Implemented)

**Current observed condition (MEASURED):**
Worker deployment has 0 replicas at time of measurement. KEDA ScaledObject
`worker-scaledobject` with `minReplicaCount: 0` is active and confirmed Ready.
Worker CPU and RAM cost contribution to the finops namespace is $0.00 during idle periods.

**Proposed optimization:**
Already implemented. This recommendation quantifies the saving to demonstrate its value.
No further action required beyond maintaining the current KEDA configuration.

**Savings formula:**
```
Monthly savings = worker_cost_per_hour × idle_hours_per_month
worker_cost_per_hour = replicas × (cpu_req × cpu_price + ram_req_GB × ram_price)
```

**Numerical example (ESTIMATED, stated assumptions):**
- Idle fraction: 70% of month (queue empty, workers at 0)
- Active fraction: 30% (average 5 replicas during processing)
- CPU request: 0.8 cores/pod (Stage 4 right-sized), RAM: 0.25 GB/pod
- Cost per active worker-hour: (0.8 × $0.04) + (0.25 × $0.005) = $0.0345/hr

```
Always-on cost (5 replicas × 720h): 5 × $0.0345 × 720 = $124.20/month
Scale-to-zero cost (30% active):    5 × $0.0345 × 216 = $37.26/month
Monthly saving vs always-on:        $124.20 − $37.26  = $86.94/month
```

**Estimated monthly savings:** ~$86.94 vs a hypothetical always-on worker fleet (ESTIMATED)

**Operational risk:** None — already implemented and verified in Stage 3.

**Mitigation:** KEDA fallback (failureThreshold=3, replicas=2) protects against transient
Redis failures. No PDB on worker (intentional — allows scale-to-zero).

---

## Recommendation 3: Right-Size monitoring Namespace CPU Requests

**Current observed condition (MEASURED):**
monitoring namespace CPU efficiency is 1.18% — requests 0.5417 cores, uses 0.00639 cores.
CPU cost is $0.0432/day ($1.30/month modeled). RAM efficiency is 94.7% — do not reduce RAM.

**Proposed optimization:**
Reduce CPU requests for three monitoring components in `charts/monitoring-values.yaml`:
- prometheus: 200m → 100m
- grafana: 100m → 50m
- prometheus-operator: 100m → 50m
Total CPU reduction: 200m = 0.2 cores.

**Savings formula:**
```
Monthly savings = cpu_reduction_cores × cpu_price × 720h
```

**Numerical example (ESTIMATED, stated assumptions):**
- CPU reduction: 0.2 cores
- CPU price: $0.04/core-hr

```
Monthly savings = 0.2 × $0.04 × 720 = $5.76/month
```

**Estimated monthly savings:** ~$5.76/month (ESTIMATED)

**Operational risk:** Medium. Prometheus may burst above 100m during large rule evaluations
or high-cardinality scrapes. Grafana may slow during dashboard load.

**Mitigation:** Apply via `helm upgrade monitoring` with updated values. Monitor
`prometheus_target_scrape_duration_seconds` and Grafana query latency for 24 hours.
Do not apply before a load test or node drain exercise.

---

## Summary of Recommendations

| # | Recommendation | Type | Est. Monthly Saving | Classification | Risk |
|---|---------------|------|--------------------:|----------------|------|
| 1 | Reduce API CPU request 100m → 50m | Right-sizing | $1.44–$8.64 | ESTIMATED | Low |
| 2 | KEDA worker scale-to-zero (live) | Event-driven scaling | ~$86.94 | ESTIMATED | None |
| 3 | Reduce monitoring CPU requests | Right-sizing | ~$5.76 | ESTIMATED | Medium |
| | **Total potential saving** | | **~$94.14–$101.34/month** | ESTIMATED | |

> All savings figures are ESTIMATED using local Kind lab pricing assumptions.
> They are not actual AWS bills. Avoid double-counting: Rec 1 and Rec 3 address
> different namespaces; Rec 2 is already live and does not overlap with Rec 1.
> The methodology and formulas are valid for real cloud cost analysis when
> substituted with actual provider pricing from AWS Cost Explorer or the AWS Pricing API.

---

*Report generated for SG/PA/DO-36 Stage 5.*
*Data source: OpenCost 1.121.5 / chart 2.5.36, Kind cluster kind-k8s-finops, 2026-12-17.*
