document.addEventListener('DOMContentLoaded', () => {
    // State management
    let messages = [];
    let activeFilter = 'ALL';
    let sseSource = null;

    // Cache DOM Elements
    const statusText = document.getElementById('status-text');
    const statusIndicator = document.getElementById('status-indicator');
    const btnConnect = document.getElementById('btn-connect');
    const btnDisconnect = document.getElementById('btn-disconnect');
    
    // Config Elements
    const cfgHost = document.getElementById('cfg-host');
    const cfgPort = document.getElementById('cfg-port');
    const cfgSystemId = document.getElementById('cfg-system-id');
    const cfgBindType = document.getElementById('cfg-bind-type');
    const cfgSource = document.getElementById('cfg-source');

    // KPI Elements
    const metricSent = document.getElementById('metric-sent');
    const metricDelivered = document.getElementById('metric-delivered');
    const metricFailed = document.getElementById('metric-failed');
    const metricInbound = document.getElementById('metric-inbound');
    const successRateText = document.getElementById('success-rate');

    // Send Form
    const sendForm = document.getElementById('send-sms-form');
    const destInput = document.getElementById('sms-destination');
    const sourceInput = document.getElementById('sms-source');
    const textInput = document.getElementById('sms-text');
    const charCount = document.getElementById('char-count');
    const btnSend = document.getElementById('btn-send');

    // Terminal
    const terminal = document.getElementById('terminal-view');
    const btnClearLogs = document.getElementById('btn-clear-logs');

    // Ledger
    const ledgerBody = document.getElementById('ledger-body');
    const filterButtons = document.querySelectorAll('.filter-btn');

    // Character Counter
    textInput.addEventListener('input', () => {
        const len = textInput.value.length;
        charCount.textContent = `${len}/160`;
        if (len > 160) {
            charCount.style.color = '#ef4444';
        } else {
            charCount.style.color = '#94a3b8';
        }
    });

    // 1. Fetch Config & Status
    async function loadStatus() {
        try {
            const res = await fetch('/api/smpp/status');
            const data = await res.json();
            updateStatusUI(data.status);
            
            cfgHost.textContent = data.host;
            cfgPort.textContent = data.port;
            cfgSystemId.textContent = data.systemId;
            cfgBindType.textContent = data.bindType;
            cfgSource.textContent = data.sourceAddress;
            
            sourceInput.value = data.sourceAddress;
        } catch (e) {
            appendLog('ERROR', 'Failed to retrieve connection properties: ' + e.message);
        }
    }

    // 2. Fetch SMS Logs
    async function loadLogs() {
        try {
            const res = await fetch('/api/sms/logs');
            messages = await res.json();
            renderLedger();
            updateMetricsFromLocal();
        } catch (e) {
            appendLog('ERROR', 'Failed to load transaction ledger: ' + e.message);
        }
    }

    // 3. Fetch Metrics
    async function loadMetrics() {
        try {
            const res = await fetch('/api/sms/metrics');
            const data = await res.json();
            updateMetricsUI(data);
        } catch (e) {
            console.error('Failed to load metrics', e);
        }
    }

    // 4. Update Status UI
    function updateStatusUI(status) {
        statusText.textContent = status;
        statusIndicator.className = `status-indicator ${status}`;
        
        if (status === 'CONNECTED') {
            btnConnect.style.display = 'none';
            btnDisconnect.style.display = 'flex';
        } else if (status === 'DISCONNECTED') {
            btnConnect.style.display = 'flex';
            btnDisconnect.style.display = 'none';
            btnConnect.disabled = false;
            btnConnect.innerHTML = '<i class="pulse-dot"></i>Connect';
        } else if (status === 'CONNECTING') {
            btnConnect.style.display = 'flex';
            btnDisconnect.style.display = 'none';
            btnConnect.disabled = true;
            btnConnect.innerHTML = '<i class="pulse-dot"></i>Connecting...';
        }
    }

    // 5. Connect and Disconnect Handlers
    btnConnect.addEventListener('click', async () => {
        try {
            updateStatusUI('CONNECTING');
            appendLog('INFO', 'Initiating manual bind request...');
            const res = await fetch('/api/smpp/connect', { method: 'POST' });
            const data = await res.json();
            appendLog('INFO', data.message);
        } catch (e) {
            appendLog('ERROR', 'Connect request failed: ' + e.message);
            updateStatusUI('DISCONNECTED');
        }
    });

    btnDisconnect.addEventListener('click', async () => {
        try {
            appendLog('INFO', 'Initiating session teardown...');
            const res = await fetch('/api/smpp/disconnect', { method: 'POST' });
            const data = await res.json();
            appendLog('INFO', data.message);
        } catch (e) {
            appendLog('ERROR', 'Disconnect request failed: ' + e.message);
        }
    });

    // 6. Send SMS Submission
    sendForm.addEventListener('submit', async (e) => {
        e.preventDefault();
        
        const payload = {
            destination: destInput.value.trim(),
            text: textInput.value.trim(),
            source: sourceInput.value.trim() || null
        };

        if (!payload.destination || !payload.text) {
            alert('Please fill out destination number and text body.');
            return;
        }

        try {
            btnSend.disabled = true;
            btnSend.textContent = 'Submitting...';
            
            appendLog('INFO', `Submitting MT message to destination ${payload.destination}...`);
            
            const res = await fetch('/api/sms/send', {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify(payload)
            });
            
            if (res.ok) {
                const sentMsg = await res.json();
                appendLog('INFO', `Outbound SMS successfully queued. Record ID: ${sentMsg.id}`);
                textInput.value = '';
                charCount.textContent = '0/160';
                charCount.style.color = '#94a3b8';
            } else {
                const errData = await res.json();
                appendLog('ERROR', `Server rejected submission: ${errData.message || 'Unknown error'}`);
            }
        } catch (err) {
            appendLog('ERROR', 'Submission failure: ' + err.message);
        } finally {
            btnSend.disabled = false;
            btnSend.textContent = 'Send Message';
        }
    });

    // 7. Render Ledger Table
    function renderLedger() {
        ledgerBody.innerHTML = '';
        
        const filtered = messages.filter(msg => {
            if (activeFilter === 'ALL') return true;
            if (activeFilter === 'OUTBOUND') return msg.direction === 'OUTBOUND';
            if (activeFilter === 'INBOUND') return msg.direction === 'INBOUND';
            if (activeFilter === 'FAILED') return msg.status === 'FAILED';
            return true;
        });

        if (filtered.length === 0) {
            ledgerBody.innerHTML = '<tr><td colspan="7" class="empty-state">No transaction logs available matching selection</td></tr>';
            return;
        }

        filtered.forEach(msg => {
            const tr = document.createElement('tr');
            
            const time = new Date(msg.createdAt).toLocaleTimeString([], { hour: '2-digit', minute: '2-digit', second: '2-digit' });
            const date = new Date(msg.createdAt).toLocaleDateString([], { month: 'short', day: 'numeric' });
            
            const directionBadge = msg.direction === 'INBOUND' 
                ? '<span class="badge badge-inbound">← MO Inbound</span>' 
                : '<span class="badge badge-outbound">→ MT Outbound</span>';
                
            let statusBadge = '';
            if (msg.status === 'FAILED') {
                statusBadge = `<span class="badge badge-status FAILED" data-tooltip="${msg.errorMessage || 'Unknown Error'}">FAILED ⓘ</span>`;
            } else {
                statusBadge = `<span class="badge badge-status ${msg.status}">${msg.status}</span>`;
            }

            tr.innerHTML = `
                <td style="font-weight:700;">#${msg.id}</td>
                <td><code style="color:#a78bfa;font-size:0.8rem;">${msg.messageId || 'N/A'}</code></td>
                <td>${directionBadge}</td>
                <td><code style="font-weight:600;">${msg.source}</code></td>
                <td><code style="font-weight:600;">${msg.destination}</code></td>
                <td><div class="text-cell" title="${msg.text}">${escapeHtml(msg.text)}</div></td>
                <td>${statusBadge}</td>
                <td>
                    <div style="font-size:0.85rem;font-weight:500;">${time}</div>
                    <div style="font-size:0.75rem;color:var(--color-text-muted);">${date}</div>
                </td>
            `;
            
            ledgerBody.appendChild(tr);
        });
    }

    // 8. Filters Toggle
    filterButtons.forEach(btn => {
        btn.addEventListener('click', () => {
            filterButtons.forEach(b => b.classList.remove('active'));
            btn.classList.add('active');
            activeFilter = btn.dataset.filter;
            renderLedger();
        });
    });

    // 9. SSE Real-time Stream Subscriptions
    function setupSSE() {
        if (sseSource) {
            sseSource.close();
        }

        sseSource = new EventSource('/api/stream/events');

        sseSource.addEventListener('handshake', (e) => {
            appendLog('SYSTEM', e.data);
        });

        sseSource.addEventListener('status', (e) => {
            updateStatusUI(e.data);
            appendLog('SYSTEM', `SMPP state transition: ${e.data}`);
        });

        sseSource.addEventListener('log', (e) => {
            appendLog('SMSC', e.data);
        });

        sseSource.addEventListener('metrics', (e) => {
            try {
                const metrics = JSON.parse(e.data);
                updateMetricsUI(metrics);
            } catch (err) {
                console.error(err);
            }
        });

        sseSource.addEventListener('message', (e) => {
            try {
                const msg = JSON.parse(e.data);
                
                // Add or replace in local cache
                const index = messages.findIndex(m => m.id === msg.id);
                if (index !== -1) {
                    messages[index] = msg;
                } else {
                    messages.unshift(msg);
                }
                
                // Keep ledger size reasonably scaled
                if (messages.length > 200) {
                    messages.pop();
                }
                
                renderLedger();
                updateMetricsFromLocal();
            } catch (err) {
                console.error(err);
            }
        });

        sseSource.onerror = (e) => {
            console.error('SSE lost connection, retrying...', e);
            appendLog('SYSTEM', 'Warning: Lost event stream stream. Retrying connection...');
        };
    }

    // 10. Metrics Math
    function updateMetricsFromLocal() {
        const outbound = messages.filter(m => m.direction === 'OUTBOUND');
        const delivered = outbound.filter(m => m.status === 'DELIVERED').length;
        const failed = outbound.filter(m => m.status === 'FAILED').length;
        const inbound = messages.filter(m => m.direction === 'INBOUND').length;

        const totalOut = outbound.length;
        
        metricSent.textContent = totalOut;
        metricDelivered.textContent = delivered;
        metricFailed.textContent = failed;
        metricInbound.textContent = inbound;

        if (totalOut > 0) {
            const percent = Math.round((delivered / totalOut) * 100);
            successRateText.textContent = `${percent}% Delivery Success`;
        } else {
            successRateText.textContent = '0% Delivery Success';
        }
    }

    function updateMetricsUI(metrics) {
        metricSent.textContent = metrics.totalSent;
        metricDelivered.textContent = metrics.totalDelivered;
        metricFailed.textContent = metrics.totalFailed;
        metricInbound.textContent = metrics.totalInbound;
        
        if (metrics.totalSent > 0) {
            const percent = Math.round((metrics.totalDelivered / metrics.totalSent) * 100);
            successRateText.textContent = `${percent}% Delivery Success`;
        } else {
            successRateText.textContent = '0% Delivery Success';
        }
    }

    // 11. Terminal Log Appender
    function appendLog(source, msg) {
        const time = new Date().toLocaleTimeString([], { hour: '2-digit', minute: '2-digit', second: '2-digit', fractionalSecondDigits: 3 });
        
        const line = document.createElement('div');
        line.className = 'log-line';
        
        let typeClass = 'log-info';
        if (source === 'ERROR') typeClass = 'log-error';
        if (source === 'SYSTEM') typeClass = 'log-warn';
        
        line.innerHTML = `
            <span class="log-time">[${time}]</span>
            <span class="log-source" style="font-weight:700;color:#c084fc;">[${source}]</span>
            <span class="${typeClass}">${escapeHtml(msg)}</span>
        `;
        
        terminal.appendChild(line);
        terminal.scrollTop = terminal.scrollHeight;
    }

    // Clear Terminal Logs
    btnClearLogs.addEventListener('click', () => {
        terminal.innerHTML = '<div class="log-line"><span class="log-time">['+new Date().toLocaleTimeString()+']</span> <span class="log-source">[SYSTEM]</span> <span class="log-info">Console logs cleared.</span></div>';
    });

    // Helper: Escape HTML
    function escapeHtml(text) {
        if (!text) return '';
        return text
            .replace(/&/g, "&amp;")
            .replace(/</g, "&lt;")
            .replace(/>/g, "&gt;")
            .replace(/"/g, "&quot;")
            .replace(/'/g, "&#039;");
    }

    // Bootstrap Initialization
    loadStatus();
    loadLogs();
    loadMetrics();
    setupSSE();
});
