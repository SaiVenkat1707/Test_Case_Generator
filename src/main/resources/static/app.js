const uploadBtn = document.getElementById("uploadBtn");
const generateBtn = document.getElementById("generateBtn");
const refreshCoverageBtn = document.getElementById("refreshCoverageBtn");
const fileInput = document.getElementById("specFile");
const backendStatusEl = document.getElementById("backendStatus");

const uploadStatus = document.getElementById("uploadStatus");
const generateStatus = document.getElementById("generateStatus");

const resultsEmpty = document.getElementById("resultsEmpty");
const results = document.getElementById("results");
const specIdEl = document.getElementById("specId");
const testCountEl = document.getElementById("testCount");
const ruleCountEl = document.getElementById("ruleCount");
const semanticCountEl = document.getElementById("semanticCount");
const aiStatusEl = document.getElementById("aiStatus");
const aiMessageEl = document.getElementById("aiMessage");
const endpointCoverageEl = document.getElementById("endpointCoverage");
const responseCoverageEl = document.getElementById("responseCoverage");
const testsPreviewEl = document.getElementById("testsPreview");
const downloadLink = document.getElementById("downloadLink");
const coverageJsonLink = document.getElementById("coverageJsonLink");
const coverageHtmlLink = document.getElementById("coverageHtmlLink");
const copySpecIdBtn = document.getElementById("copySpecIdBtn");
const themeToggleBtn = document.getElementById("themeToggleBtn");

let currentSpecId = null;

initTheme();
checkBackendHealth();

setStatus(uploadStatus, "", "neutral");
setStatus(generateStatus, "", "neutral");

uploadBtn.addEventListener("click", async () => {
  const file = fileInput.files && fileInput.files[0];
  if (!file) {
    setStatus(uploadStatus, "Please select a JSON/YAML file.", "error");
    return;
  }

  setStatus(uploadStatus, "Uploading specification...", "neutral");
  setLoading(uploadBtn, true);
  generateBtn.disabled = true;
  currentSpecId = null;
  clearResults();

  try {
    const formData = new FormData();
    formData.append("file", file);

    const res = await fetch("/upload-spec", {
      method: "POST",
      body: formData,
    });
    const json = await safeJson(res);
    if (!res.ok) {
      throw new Error(readError(json, `Upload failed (${res.status})`));
    }

    currentSpecId = json.specId;
    setStatus(uploadStatus, `Upload complete. specId=${currentSpecId}`, "success");
    generateBtn.disabled = false;
  } catch (err) {
    setStatus(uploadStatus, err.message || "Upload failed.", "error");
  } finally {
    setLoading(uploadBtn, false);
  }
});

generateBtn.addEventListener("click", async () => {
  if (!currentSpecId) {
    setStatus(generateStatus, "Upload a spec first.", "error");
    return;
  }

  generateBtn.disabled = true;
  setStatus(generateStatus, "Generating tests...", "neutral");
  setLoading(generateBtn, true);

  try {
    const res = await fetch("/generate-tests", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ specId: currentSpecId }),
    });
    const json = await safeJson(res);
    if (!res.ok) {
      throw new Error(readError(json, `Generate failed (${res.status})`));
    }

    renderResults(json);
    setStatus(generateStatus, "Generation complete.", "success");
  } catch (err) {
    setStatus(generateStatus, err.message || "Generate failed.", "error");
  } finally {
    generateBtn.disabled = false;
    setLoading(generateBtn, false);
  }
});

refreshCoverageBtn.addEventListener("click", async () => {
  if (!currentSpecId) return;
  setLoading(refreshCoverageBtn, true);
  try {
    const res = await fetch(`/coverage/${encodeURIComponent(currentSpecId)}`);
    const json = await safeJson(res);
    if (!res.ok) {
      throw new Error(readError(json, `Coverage read failed (${res.status})`));
    }
    endpointCoverageEl.textContent = `${json.endpointCoverage ?? 0}%`;
    responseCoverageEl.textContent = `${json.responseCodeCoverage ?? 0}%`;
    setStatus(generateStatus, "Coverage refreshed.", "success");
  } catch (err) {
    setStatus(generateStatus, err.message || "Failed to refresh coverage.", "error");
  } finally {
    setLoading(refreshCoverageBtn, false);
  }
});

copySpecIdBtn.addEventListener("click", async () => {
  const value = specIdEl.textContent ? specIdEl.textContent.trim() : "";
  if (!value) {
    setStatus(generateStatus, "No spec ID to copy yet.", "error");
    return;
  }
  try {
    await navigator.clipboard.writeText(value);
    setStatus(generateStatus, "Spec ID copied.", "success");
  } catch (_err) {
    setStatus(generateStatus, "Could not copy Spec ID.", "error");
  }
});

themeToggleBtn.addEventListener("click", () => {
  const darkEnabled = document.body.classList.toggle("dark");
  localStorage.setItem("tcg_theme", darkEnabled ? "dark" : "light");
});

function renderResults(data) {
  resultsEmpty.classList.add("hidden");
  results.classList.remove("hidden");
  refreshCoverageBtn.classList.remove("hidden");

  specIdEl.textContent = data.specId ?? "";
  testCountEl.textContent = String(data.testCount ?? 0);
  ruleCountEl.textContent = String(data.ruleBasedTestCount ?? 0);
  semanticCountEl.textContent = String(data.semanticTestCount ?? 0);
  const aiStatus = data.aiServiceStatus || "unknown";
  aiStatusEl.textContent = aiStatus;
  aiStatusEl.className = "badge";
  if (aiStatus !== "ok") {
    aiStatusEl.classList.add("badge-bad");
    const aiMsg = data.aiServiceMessage != null ? String(data.aiServiceMessage).trim() : "";
    aiMessageEl.textContent = aiMsg || "AI service unavailable. Showing rule-based tests only.";
    setStatus(aiMessageEl, aiMessageEl.textContent, "error");
  } else {
    aiStatusEl.classList.add("badge-ok");
    const aiMsg = data.aiServiceMessage != null ? String(data.aiServiceMessage).trim() : "";
    aiMessageEl.textContent = aiMsg || "AI semantic generation completed successfully.";
    setStatus(aiMessageEl, aiMessageEl.textContent, "success");
  }

  const coverage = data.coverage || {};
  endpointCoverageEl.textContent = `${coverage.endpointCoverage ?? 0}%`;
  responseCoverageEl.textContent = `${coverage.responseCodeCoverage ?? 0}%`;

  testsPreviewEl.textContent = JSON.stringify(data.testsPreview ?? [], null, 2);

  if (data.specId) {
    downloadLink.href = `/download-tests/${encodeURIComponent(data.specId)}`;
    downloadLink.classList.remove("hidden");
    coverageJsonLink.href = `/coverage/${encodeURIComponent(data.specId)}`;
    coverageHtmlLink.href = `/coverage/${encodeURIComponent(data.specId)}/html`;
    coverageJsonLink.classList.remove("hidden");
    coverageHtmlLink.classList.remove("hidden");
  } else {
    downloadLink.classList.add("hidden");
    coverageJsonLink.classList.add("hidden");
    coverageHtmlLink.classList.add("hidden");
  }
}

function clearResults() {
  results.classList.add("hidden");
  resultsEmpty.classList.remove("hidden");
  downloadLink.classList.add("hidden");
  coverageJsonLink.classList.add("hidden");
  coverageHtmlLink.classList.add("hidden");
  refreshCoverageBtn.classList.add("hidden");
  testsPreviewEl.textContent = "";
  aiStatusEl.textContent = "unknown";
  aiStatusEl.className = "badge badge-neutral";
  setStatus(aiMessageEl, "", "neutral");
}

function readError(json, fallback) {
  if (!json) return fallback;
  const err = json.error;
  if (typeof err === "string" && err.trim()) return err;
  if (err && typeof err === "object" && err.message != null && String(err.message).trim()) {
    return String(err.message);
  }
  if (json.message != null && String(json.message).trim()) return String(json.message);
  // RFC 7807 / Spring ProblemDetail
  if (json.detail != null && String(json.detail).trim()) return String(json.detail);
  if (json.title != null && String(json.title).trim()) return String(json.title);
  if (Array.isArray(json.errors) && json.errors.length) {
    const first = json.errors[0];
    if (typeof first === "string" && first.trim()) return first;
    if (first && first.defaultMessage) return String(first.defaultMessage);
  }
  return fallback;
}

async function safeJson(res) {
  try {
    return await res.json();
  } catch (_e) {
    return null;
  }
}

async function checkBackendHealth() {
  try {
    const res = await fetch("/health");
    const json = await safeJson(res);
    if (!res.ok || !json || json.status !== "ok") {
      backendStatusEl.textContent = "Backend unavailable";
      backendStatusEl.className = "badge badge-bad";
      return;
    }
    backendStatusEl.textContent = "Backend healthy";
    backendStatusEl.className = "badge badge-ok";
  } catch (_err) {
    backendStatusEl.textContent = "Backend unavailable";
    backendStatusEl.className = "badge badge-bad";
  }
}

function setStatus(element, message, type) {
  element.textContent = message;
  if (type === "error") {
    element.style.color = "#b91c1c";
    return;
  }
  if (type === "success") {
    element.style.color = "#15803d";
    return;
  }
  element.style.color = "#475569";
}

function setLoading(button, loading) {
  if (!button) return;
  if (loading) {
    button.dataset.prevDisabled = button.disabled ? "true" : "false";
    button.classList.add("loading");
    button.disabled = true;
    return;
  }
  button.classList.remove("loading");
  const prevDisabled = button.dataset.prevDisabled === "true";
  button.disabled = prevDisabled;
  delete button.dataset.prevDisabled;
}

function initTheme() {
  const savedTheme = localStorage.getItem("tcg_theme");
  if (savedTheme === "dark") {
    document.body.classList.add("dark");
  }
}

