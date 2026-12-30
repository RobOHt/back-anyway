// Keeps the count and stops at five. The server checks both again.
const count = () => {
  const out = document.getElementById("count");
  if (!out) return;
  const max = Number(out.dataset.max), boxes = [...document.querySelectorAll("#night [name=pick]")];
  const n = boxes.filter((b) => b.checked).length;
  out.textContent = `${n} of ${max} chosen`;
  for (const b of boxes) b.disabled = !b.checked && n >= max;
};
document.addEventListener("change", count);
document.addEventListener("htmx:afterSettle", count);
document.addEventListener("htmx:historyRestore", count);
window.addEventListener("pageshow", count);
count();
for (const type of ["htmx:sendError", "htmx:responseError"])
  document.addEventListener(type, () => { const out = document.getElementById("count"); if (out) out.textContent = "That did not get through. Try again."; });
