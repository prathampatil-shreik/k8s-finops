// API_BASE is empty when served by Nginx (same origin via proxy_pass).
// Override with a full URL for local development without Docker:
//   const API_BASE = 'http://localhost:8080';
const API_BASE = 'http://localhost:8080';

let currentFilter = 'ALL';
let allTasks = [];

// ── Polling ──────────────────────────────────────────────────────────────────

async function refresh() {
    try {
        const [statsRes, queueRes, tasksRes] = await Promise.all([
            fetch(`${API_BASE}/api/tasks/stats`),
            fetch(`${API_BASE}/api/queue/stats`),
            fetch(`${API_BASE}/api/tasks`),
        ]);

        if (!statsRes.ok || !queueRes.ok || !tasksRes.ok) return;

        const stats = await statsRes.json();
        const queue = await queueRes.json();
        allTasks   = await tasksRes.json();

        renderStats(stats, queue);
        renderTable();
    } catch (_) {
        // Silently ignore network errors during polling — the dot will stop pulsing
        // if the API is down, which is visible feedback enough.
    }
}

function renderStats(stats, queue) {
    document.getElementById('stat-total').textContent      = stats.total;
    document.getElementById('stat-pending').textContent    = stats.pending;
    document.getElementById('stat-processing').textContent = stats.processing;
    document.getElementById('stat-completed').textContent  = stats.completed;
    document.getElementById('stat-failed').textContent     = stats.failed;
    document.getElementById('stat-queue').textContent      = queue.queueLength;
}

function renderTable() {
    const filtered = currentFilter === 'ALL'
        ? allTasks
        : allTasks.filter(t => t.status === currentFilter);

    // Sort newest first.
    filtered.sort((a, b) => (b.createdAt || '').localeCompare(a.createdAt || ''));

    const tbody = document.getElementById('task-tbody');
    const empty = document.getElementById('empty-msg');

    if (filtered.length === 0) {
        tbody.innerHTML = '';
        empty.classList.remove('hidden');
        return;
    }

    empty.classList.add('hidden');
    tbody.innerHTML = filtered.map(t => `
        <tr>
            <td class="id-cell" title="${t.id}">${t.id}</td>
            <td>${escHtml(t.name)}</td>
            <td><span class="badge badge-${t.status}">${t.status}</span></td>
            <td>${formatTime(t.createdAt)}</td>
            <td>${t.processingDurationMs ?? '—'}</td>
            <td>${t.retryCount ?? 0}</td>
        </tr>
    `).join('');
}

// ── Form submission ───────────────────────────────────────────────────────────

document.getElementById('task-form').addEventListener('submit', async (e) => {
    e.preventDefault();
    const name    = document.getElementById('task-name').value.trim();
    const payload = document.getElementById('task-payload').value.trim();
    const msg     = document.getElementById('form-message');

    try {
        const res = await fetch(`${API_BASE}/api/tasks`, {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify({ name, payload: payload || null }),
        });

        if (res.status === 202) {
            msg.textContent = `✓ Task "${name}" submitted`;
            msg.className = 'form-message success';
            document.getElementById('task-name').value = '';
            document.getElementById('task-payload').value = '';
            refresh();
        } else {
            const err = await res.json();
            msg.textContent = `✗ ${err.detail || 'Submission failed'}`;
            msg.className = 'form-message error';
        }
    } catch (_) {
        msg.textContent = '✗ Could not reach the API';
        msg.className = 'form-message error';
    }

    setTimeout(() => { msg.textContent = ''; }, 4000);
});

// ── Filter buttons ────────────────────────────────────────────────────────────

document.querySelectorAll('.filter-btn').forEach(btn => {
    btn.addEventListener('click', () => {
        document.querySelectorAll('.filter-btn').forEach(b => b.classList.remove('active'));
        btn.classList.add('active');
        currentFilter = btn.dataset.filter;
        renderTable();
    });
});

// ── Helpers ───────────────────────────────────────────────────────────────────

function escHtml(str) {
    return String(str)
        .replace(/&/g, '&amp;')
        .replace(/</g, '&lt;')
        .replace(/>/g, '&gt;');
}

function formatTime(iso) {
    if (!iso) return '—';
    const d = new Date(iso);
    return d.toLocaleTimeString();
}

// ── Start ─────────────────────────────────────────────────────────────────────

refresh();
setInterval(refresh, 3000);
