#Requires -Version 5.1
<#
.SYNOPSIS
    Recreates the k8s-finops Kind cluster from scratch.

.DESCRIPTION
    Recreates the complete SG/PA/DO-36 environment on a NEW disposable Kind cluster.
    NEVER run this against an existing cluster you want to keep.
    The script checks for an existing cluster and stops if one is found.

.PREREQUISITES
    - Docker Desktop running
    - kind v0.33.0+
    - kubectl v1.36+
    - Helm v3.17+
    - Java 21 + Maven 3.9+ (for building app images)

.USAGE
    # Dry-run check only (no cluster created):
    .\recreate-cluster.ps1 -CheckOnly

    # Full recreation on a new cluster:
    .\recreate-cluster.ps1

    # Override cluster name (for disposable test):
    .\recreate-cluster.ps1 -ClusterName k8s-finops-test

.PINNED VERSIONS
    Kind cluster:          k8s-finops (configurable)
    kube-prometheus-stack: 94.5.0  (local tgz)
    metrics-server:        3.12.2
    prometheus-adapter:    4.11.0
    keda:                  2.17.1
    vpa:                   1.8.1
    opencost:              2.5.36
#>

[CmdletBinding()]
param(
    [string]$ClusterName = "k8s-finops",
    [switch]$CheckOnly
)

Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"

$ProjectRoot = Split-Path -Parent $MyInvocation.MyCommand.Path | Split-Path -Parent
$Context     = "kind-$ClusterName"

# ---------------------------------------------------------------------------
# Helpers
# ---------------------------------------------------------------------------
function Log  { param([string]$Msg) Write-Host "[INFO]  $Msg" -ForegroundColor Cyan }
function OK   { param([string]$Msg) Write-Host "[OK]    $Msg" -ForegroundColor Green }
function Warn { param([string]$Msg) Write-Host "[WARN]  $Msg" -ForegroundColor Yellow }
function Fail { param([string]$Msg) Write-Host "[ERROR] $Msg" -ForegroundColor Red; exit 1 }

function Require-Command {
    param([string]$Cmd, [string]$Hint)
    if (-not (Get-Command $Cmd -ErrorAction SilentlyContinue)) {
        Fail "Required command '$Cmd' not found. $Hint"
    }
    OK "$Cmd found"
}

function Wait-Rollout {
    param([string]$Namespace, [string]$Deployment, [int]$TimeoutSec = 180)
    Log "Waiting for deployment/$Deployment in $Namespace ..."
    kubectl rollout status deployment/$Deployment -n $Namespace --timeout="${TimeoutSec}s"
    if ($LASTEXITCODE -ne 0) { Fail "Deployment $Deployment did not become ready in ${TimeoutSec}s" }
}

function Wait-Pods {
    param([string]$Namespace, [string]$Label, [int]$TimeoutSec = 180)
    Log "Waiting for pods -l $Label in $Namespace ..."
    kubectl wait pod -n $Namespace -l $Label --for=condition=Ready --timeout="${TimeoutSec}s"
    if ($LASTEXITCODE -ne 0) { Fail "Pods -l $Label in $Namespace not ready in ${TimeoutSec}s" }
}

# ---------------------------------------------------------------------------
# Step 1 — Prerequisite checks
# ---------------------------------------------------------------------------
Log "=== Step 1: Checking prerequisites ==="
Require-Command "docker"  "Install Docker Desktop from https://www.docker.com/products/docker-desktop"
Require-Command "kind"    "Install Kind: https://kind.sigs.k8s.io/docs/user/quick-start/#installation"
Require-Command "kubectl" "Install kubectl: https://kubernetes.io/docs/tasks/tools/"
Require-Command "helm"    "Install Helm: https://helm.sh/docs/intro/install/"
Require-Command "mvn"     "Install Maven 3.9+: https://maven.apache.org/download.cgi"

# Docker running?
docker info 2>&1 | Out-Null
if ($LASTEXITCODE -ne 0) { Fail "Docker is not running. Start Docker Desktop first." }
OK "Docker is running"

if ($CheckOnly) {
    OK "CheckOnly mode — all prerequisites satisfied. Exiting."
    exit 0
}

# ---------------------------------------------------------------------------
# Step 2 — Guard: never overwrite an existing cluster
# ---------------------------------------------------------------------------
Log "=== Step 2: Checking for existing cluster '$ClusterName' ==="
$existing = kind get clusters 2>&1
if ($existing -match [regex]::Escape($ClusterName)) {
    Fail "Cluster '$ClusterName' already exists. This script will NOT delete it. " +
         "Use a different -ClusterName for a disposable test cluster."
}
OK "No existing cluster named '$ClusterName' — safe to proceed"

# ---------------------------------------------------------------------------
# Step 3 — Create Kind cluster
# ---------------------------------------------------------------------------
Log "=== Step 3: Creating Kind cluster '$ClusterName' ==="
$kindConfig = Join-Path $ProjectRoot "config\kind-config.yaml"
if (-not (Test-Path $kindConfig)) { Fail "Kind config not found: $kindConfig" }

kind create cluster --name $ClusterName --config $kindConfig
if ($LASTEXITCODE -ne 0) { Fail "kind create cluster failed" }
OK "Kind cluster '$ClusterName' created"

kubectl config use-context $Context
if ($LASTEXITCODE -ne 0) { Fail "kubectl context switch failed" }
OK "kubectl context set to $Context"

# ---------------------------------------------------------------------------
# Step 4 — Build and load application images
# ---------------------------------------------------------------------------
Log "=== Step 4: Building application Docker images ==="

$images = @(
    @{ Name = "k8s-finops-api";      Path = "app\api" },
    @{ Name = "k8s-finops-worker";   Path = "app\worker" },
    @{ Name = "k8s-finops-frontend"; Path = "app\frontend" }
)

foreach ($img in $images) {
    $imgPath = Join-Path $ProjectRoot $img.Path
    Log "Building $($img.Name) from $imgPath ..."

    # Build Java images with Maven first
    if ($img.Name -ne "k8s-finops-frontend") {
        Push-Location $imgPath
        mvn package -q -DskipTests
        if ($LASTEXITCODE -ne 0) { Fail "Maven build failed for $($img.Name)" }
        Pop-Location
    }

    docker build -t "$($img.Name):latest" $imgPath
    if ($LASTEXITCODE -ne 0) { Fail "docker build failed for $($img.Name)" }

    Log "Loading $($img.Name) into Kind ..."
    kind load docker-image "$($img.Name):latest" --name $ClusterName
    if ($LASTEXITCODE -ne 0) { Fail "kind load failed for $($img.Name)" }
    OK "$($img.Name) loaded"
}

# ---------------------------------------------------------------------------
# Step 5 — Create namespaces
# ---------------------------------------------------------------------------
Log "=== Step 5: Creating namespaces ==="
foreach ($ns in @("finops", "monitoring", "keda", "opencost")) {
    kubectl create namespace $ns --dry-run=client -o yaml | kubectl apply -f -
    OK "Namespace $ns ready"
}

# ---------------------------------------------------------------------------
# Step 6 — Install kube-prometheus-stack (monitoring)
# ---------------------------------------------------------------------------
Log "=== Step 6: Installing kube-prometheus-stack 94.5.0 ==="
$monChart  = Join-Path $ProjectRoot "charts\kube-prometheus-stack-94.5.0.tgz"
$monValues = Join-Path $ProjectRoot "charts\monitoring-values.yaml"
if (-not (Test-Path $monChart))  { Fail "Chart not found: $monChart" }
if (-not (Test-Path $monValues)) { Fail "Values not found: $monValues" }

helm upgrade --install monitoring $monChart `
    --namespace monitoring `
    --values $monValues `
    --timeout 10m `
    --wait
if ($LASTEXITCODE -ne 0) { Fail "kube-prometheus-stack install failed" }
OK "kube-prometheus-stack installed"

# ---------------------------------------------------------------------------
# Step 7 — Install Metrics Server
# ---------------------------------------------------------------------------
Log "=== Step 7: Installing Metrics Server 3.12.2 ==="
$msValues = Join-Path $ProjectRoot "charts\metrics-server-values.yaml"
helm repo add metrics-server https://kubernetes-sigs.github.io/metrics-server/ 2>&1 | Out-Null
helm repo update metrics-server 2>&1 | Out-Null
helm upgrade --install metrics-server metrics-server/metrics-server `
    --namespace kube-system `
    --version 3.12.2 `
    --values $msValues `
    --wait
if ($LASTEXITCODE -ne 0) { Fail "Metrics Server install failed" }
OK "Metrics Server installed"

# ---------------------------------------------------------------------------
# Step 8 — Install Prometheus Adapter
# ---------------------------------------------------------------------------
Log "=== Step 8: Installing Prometheus Adapter 4.11.0 ==="
$paValues = Join-Path $ProjectRoot "helm\prometheus-adapter-values.yaml"
if (-not (Test-Path $paValues)) { Fail "Prometheus Adapter values not found: $paValues" }

helm repo add prometheus-community https://prometheus-community.github.io/helm-charts 2>&1 | Out-Null
helm repo update prometheus-community 2>&1 | Out-Null
helm upgrade --install prometheus-adapter prometheus-community/prometheus-adapter `
    --namespace monitoring `
    --version 4.11.0 `
    --values $paValues `
    --wait
if ($LASTEXITCODE -ne 0) { Fail "Prometheus Adapter install failed" }
OK "Prometheus Adapter installed"

# ---------------------------------------------------------------------------
# Step 9 — Install KEDA
# ---------------------------------------------------------------------------
Log "=== Step 9: Installing KEDA 2.17.1 ==="
helm repo add kedacore https://kedacore.github.io/charts 2>&1 | Out-Null
helm repo update kedacore 2>&1 | Out-Null
helm upgrade --install keda kedacore/keda `
    --namespace keda `
    --version 2.17.1 `
    --wait
if ($LASTEXITCODE -ne 0) { Fail "KEDA install failed" }
OK "KEDA installed"

# ---------------------------------------------------------------------------
# Step 10 — Install VPA
# ---------------------------------------------------------------------------
Log "=== Step 10: Installing VPA 1.8.1 ==="
helm repo add cowboysysop https://cowboysysop.github.io/charts/ 2>&1 | Out-Null
helm repo update cowboysysop 2>&1 | Out-Null
helm upgrade --install vpa cowboysysop/vertical-pod-autoscaler `
    --namespace kube-system `
    --version 1.8.1 `
    --wait
if ($LASTEXITCODE -ne 0) { Fail "VPA install failed" }
OK "VPA installed"

# ---------------------------------------------------------------------------
# Step 11 — Deploy application (Stage 1)
# ---------------------------------------------------------------------------
Log "=== Step 11: Deploying application (Stage 1) ==="
$appManifest = Join-Path $ProjectRoot "manifests\stage-1-app.yaml"
kubectl apply -f $appManifest
if ($LASTEXITCODE -ne 0) { Fail "Application manifest apply failed" }

$smManifest = Join-Path $ProjectRoot "manifests\stage-1-servicemonitor.yaml"
if (Test-Path $smManifest) {
    kubectl apply -f $smManifest
}

Wait-Rollout -Namespace finops -Deployment redis    -TimeoutSec 120
Wait-Rollout -Namespace finops -Deployment api      -TimeoutSec 180
Wait-Rollout -Namespace finops -Deployment frontend -TimeoutSec 120
OK "Application deployed"

# ---------------------------------------------------------------------------
# Step 12 — Apply Stage 2 HPA
# ---------------------------------------------------------------------------
Log "=== Step 12: Applying Stage 2 HPA ==="
kubectl apply -f (Join-Path $ProjectRoot "manifests\stage-2-hpa.yaml")
if ($LASTEXITCODE -ne 0) { Fail "HPA apply failed" }
OK "api-hpa applied"

# ---------------------------------------------------------------------------
# Step 13 — Apply Stage 3 KEDA ScaledObject
# ---------------------------------------------------------------------------
Log "=== Step 13: Applying Stage 3 KEDA ScaledObject ==="
kubectl apply -f (Join-Path $ProjectRoot "manifests\keda\redis-scaledobject.yaml")
if ($LASTEXITCODE -ne 0) { Fail "ScaledObject apply failed" }
OK "worker-scaledobject applied"

# ---------------------------------------------------------------------------
# Step 14 — Apply Stage 4 VPA, resilience manifests
# ---------------------------------------------------------------------------
Log "=== Step 14: Applying Stage 4 VPA and resilience manifests ==="
kubectl apply -f (Join-Path $ProjectRoot "manifests\vpa\api-vpa.yaml")
kubectl apply -f (Join-Path $ProjectRoot "manifests\vpa\worker-vpa.yaml")
kubectl apply -f (Join-Path $ProjectRoot "manifests\resilience\priority-classes.yaml")
kubectl apply -f (Join-Path $ProjectRoot "manifests\resilience\pdbs.yaml")
kubectl apply -f (Join-Path $ProjectRoot "manifests\resilience\stage-4-patches.yaml")
if ($LASTEXITCODE -ne 0) { Fail "Stage 4 manifests apply failed" }
OK "Stage 4 manifests applied"

# ---------------------------------------------------------------------------
# Step 15 — Apply Stage 5 workload labels
# ---------------------------------------------------------------------------
Log "=== Step 15: Applying Stage 5 workload labels ==="
kubectl apply -f (Join-Path $ProjectRoot "manifests\finops\workload-labels.yaml")
if ($LASTEXITCODE -ne 0) { Fail "Workload labels apply failed" }
OK "Workload labels applied"

# ---------------------------------------------------------------------------
# Step 16 — Install OpenCost 2.5.36
# ---------------------------------------------------------------------------
Log "=== Step 16: Installing OpenCost 2.5.36 ==="
$ocValues = Join-Path $ProjectRoot "charts\opencost-values.yaml"
if (-not (Test-Path $ocValues)) { Fail "OpenCost values not found: $ocValues" }

helm repo add opencost https://opencost.github.io/opencost-helm-chart 2>&1 | Out-Null
helm repo update opencost 2>&1 | Out-Null
helm upgrade --install opencost opencost/opencost `
    --namespace opencost `
    --version 2.5.36 `
    --values $ocValues `
    --wait `
    --timeout 5m
if ($LASTEXITCODE -ne 0) { Fail "OpenCost install failed" }
OK "OpenCost installed"

# Apply ServiceMonitor for Prometheus scraping
$ocSM = Join-Path $ProjectRoot "monitoring\opencost-servicemonitor.yaml"
if (Test-Path $ocSM) {
    kubectl apply -f $ocSM
    OK "OpenCost ServiceMonitor applied"
}

# ---------------------------------------------------------------------------
# Step 17 — Import Grafana dashboard
# ---------------------------------------------------------------------------
Log "=== Step 17: Importing Grafana FinOps dashboard ==="
$dashboardFile = Join-Path $ProjectRoot "grafana\dashboards\kubernetes-finops-dashboard.json"
if (-not (Test-Path $dashboardFile)) {
    Warn "Dashboard file not found at $dashboardFile — skipping import"
} else {
    # Create a ConfigMap so Grafana sidecar picks it up (if sidecar is enabled),
    # or import via API after port-forwarding.
    # Since the monitoring stack uses persistence: false, import via API is the
    # reliable method. Instructions are printed at the end.
    OK "Dashboard file found — import manually via Grafana API (see instructions below)"
}

# ---------------------------------------------------------------------------
# Step 18 — Wait for all components to be ready
# ---------------------------------------------------------------------------
Log "=== Step 18: Final readiness checks ==="

Wait-Rollout -Namespace finops      -Deployment api      -TimeoutSec 180
Wait-Rollout -Namespace finops      -Deployment frontend -TimeoutSec 120
Wait-Rollout -Namespace finops      -Deployment redis    -TimeoutSec 120
Wait-Rollout -Namespace opencost    -Deployment opencost -TimeoutSec 180

# ---------------------------------------------------------------------------
# Step 19 — Verify autoscalers
# ---------------------------------------------------------------------------
Log "=== Step 19: Verifying autoscalers ==="
kubectl get hpa api-hpa -n finops
kubectl get scaledobject worker-scaledobject -n finops
kubectl get vpa api-vpa worker-vpa -n finops

# ---------------------------------------------------------------------------
# Step 20 — Print access instructions
# ---------------------------------------------------------------------------
Write-Host ""
Write-Host "============================================================" -ForegroundColor Green
Write-Host " CLUSTER RECREATION COMPLETE" -ForegroundColor Green
Write-Host "============================================================" -ForegroundColor Green
Write-Host ""
Write-Host "Context:  $Context"
Write-Host ""
Write-Host "--- Access services (run each in a separate PowerShell window) ---"
Write-Host ""
Write-Host "Grafana (admin/prom-operator):"
Write-Host "  kubectl port-forward -n monitoring svc/monitoring-grafana 3000:80"
Write-Host "  http://localhost:3000"
Write-Host ""
Write-Host "Prometheus:"
Write-Host "  kubectl port-forward -n monitoring svc/monitoring-kube-prometheus-prometheus 9090:9090"
Write-Host "  http://localhost:9090"
Write-Host ""
Write-Host "OpenCost UI:"
Write-Host "  kubectl port-forward -n opencost svc/opencost 9090:9090"
Write-Host "  http://localhost:9090"
Write-Host ""
Write-Host "OpenCost API:"
Write-Host "  kubectl port-forward -n opencost svc/opencost 9003:9003"
Write-Host "  http://localhost:9003/allocation/compute?window=1d"
Write-Host ""
Write-Host "--- Import Grafana dashboard ---"
Write-Host "After starting the Grafana port-forward:"
Write-Host '  $dashboard = Get-Content "grafana\dashboards\kubernetes-finops-dashboard.json" -Raw'
Write-Host '  $body = "{""dashboard"":$dashboard,""overwrite"":true,""folderId"":0}"'
Write-Host '  Invoke-RestMethod -Uri http://localhost:3000/api/dashboards/import -Method Post -Body $body -ContentType "application/json" -Headers @{Authorization="Basic YWRtaW46cHJvbS1vcGVyYXRvcg=="}'
Write-Host ""
Write-Host "============================================================" -ForegroundColor Green
