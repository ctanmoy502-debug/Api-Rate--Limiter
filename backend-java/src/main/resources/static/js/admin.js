function setAdminError(message) {
  const error = document.getElementById("adminError");
  if (!message) {
    error.classList.add("hidden");
    error.textContent = "";
    return;
  }
  error.textContent = message;
  error.classList.remove("hidden");
}

function applyAdminSummary(summary) {
  document.getElementById("totalRequestsStat").textContent = summary.totalRequests ?? 0;
  document.getElementById("blockedRequestsStat").textContent = summary.blockedRequests ?? 0;
  document.getElementById("avgLatencyStat").textContent = `${summary.avgLatencyMs ?? 0} ms`;
  document.getElementById("impactedUsersStat").textContent = summary.impactedUsers ?? 0;
}

function renderUsers(users) {
  const tbody = document.getElementById("usersTableBody");
  const emptyState = document.getElementById("usersEmpty");
  tbody.innerHTML = "";

  if (!Array.isArray(users) || users.length === 0) {
    emptyState.classList.remove("hidden");
    return;
  }

  emptyState.classList.add("hidden");
  users.forEach((user) => {
    const tierExpiresAt = user.tierExpiresAt
      ? new Date(user.tierExpiresAt).toLocaleString()
      : "Never";

    const tr = document.createElement("tr");
    tr.innerHTML = `
      <td>${user.email || "-"}</td>
      <td>${user.role || "-"}</td>
      <td>${user.tier || "-"}</td>
      <td>${tierExpiresAt}</td>
      <td>
        <div class="form-grid">
          <select class="tier-select" data-user-id="${user._id}">
            <option value="FREE" ${user.tier === "FREE" ? "selected" : ""}>FREE</option>
            <option value="PRO" ${user.tier === "PRO" ? "selected" : ""}>PRO</option>
            <option value="ENTERPRISE" ${user.tier === "ENTERPRISE" ? "selected" : ""}>ENTERPRISE</option>
            <option value="UNLIMITED" ${user.tier === "UNLIMITED" ? "selected" : ""}>UNLIMITED</option>
          </select>
          <input id="expiry-${user._id}" type="number" min="1" placeholder="Hours (optional)" />
          <button type="button" class="btn btn-outline tier-apply" data-user-id="${user._id}">Apply</button>
        </div>
      </td>
    `;
    tbody.appendChild(tr);
  });

  attachUserActionHandlers();
}

function renderAnalytics(analytics) {
  const list = document.getElementById("analyticsList");
  const emptyState = document.getElementById("analyticsEmpty");
  list.innerHTML = "";
  if (!Array.isArray(analytics) || analytics.length === 0) {
    emptyState.classList.remove("hidden");
    return;
  }

  emptyState.classList.add("hidden");
  analytics.forEach((entry) => {
    const li = document.createElement("li");
    li.innerHTML =
      `<span>${new Date(entry.timestamp).toLocaleString()}</span>` +
      `<strong>${entry.method || "-"}</strong>` +
      `<code>${entry.endpoint || "-"}</code>` +
      `<span>(${entry.algorithm || "TOKEN_BUCKET"}, cost ${entry.cost || 1})</span>`;
    list.appendChild(li);
  });
}

async function loadAdminData() {
  try {
    setAdminError("");
    const [usersRes, analyticsRes, summaryRes] = await Promise.all([
      apiRequest("/admin/users"),
      apiRequest("/admin/analytics"),
      apiRequest("/admin/analytics/summary")
    ]);

    renderUsers(usersRes.data || []);
    renderAnalytics(analyticsRes.data || []);
    applyAdminSummary(summaryRes.data || {});
  } catch {
    setAdminError("Admin access denied or server unavailable.");
    renderUsers([]);
    renderAnalytics([]);
    applyAdminSummary({
      totalRequests: 0,
      blockedRequests: 0,
      avgLatencyMs: 0,
      impactedUsers: 0
    });
  }
}

async function updateTier(userId) {
  try {
    const tierSelect = document.querySelector(`.tier-select[data-user-id="${userId}"]`);
    const expiryInput = document.getElementById(`expiry-${userId}`);

    const tier = tierSelect?.value;
    const durationHours = Number(expiryInput?.value || 0);
    const body = { tier };
    if (Number.isFinite(durationHours) && durationHours > 0) {
      body.durationHours = durationHours;
    }

    await apiRequest(`/admin/upgrade/${userId}`, {
      method: "PUT",
      body
    });
    await loadAdminData();
  } catch (error) {
    setAdminError(getApiErrorMessage(error, "Failed to update user tier."));
  }
}

function attachUserActionHandlers() {
  document.querySelectorAll(".tier-apply").forEach((button) => {
    button.addEventListener("click", async (event) => {
      const userId = event.target.dataset.userId;
      await updateTier(userId);
    });
  });
}

document.addEventListener("DOMContentLoaded", async () => {
  const me = await requireUser({ adminOnly: true });
  if (!me) {
    return;
  }
  await loadAdminData();
});
