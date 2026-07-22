(function () {
  var preference = "system";
  try {
    preference = localStorage.getItem("pulsegrid-theme") || "system";
  } catch (_) {
    // Storage may be unavailable in hardened browser contexts.
  }
  var resolved = preference === "system"
    ? (window.matchMedia("(prefers-color-scheme: dark)").matches ? "dark" : "light")
    : preference;
  document.documentElement.dataset.theme = resolved;
  document.documentElement.dataset.themePreference = preference;
})();
