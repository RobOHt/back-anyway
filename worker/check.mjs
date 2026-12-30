import { checkFile } from "./build/compileSync/js/main/productionExecutable/kotlin/back-anyway-worker.mjs";
const $ = (id) => document.getElementById(id);
let text = null;
const show = () => {
  if (text === null) return;
  $("report").innerHTML = '<p class="sub">Reading the file…</p>';
  setTimeout(() => {
    try { $("report").innerHTML = checkFile(text, Number($("arrives").value)); }
    catch (e) { console.error(e); $("report").innerHTML = '<p class="warn" role="alert">This file could not be read.</p>'; }
  }, 20);
};
$("file").addEventListener("change", async (e) => { const f = e.target.files[0]; if (f) { text = await f.text(); show(); } });
$("sample").addEventListener("click", async () => { const r = await fetch("/sample.csv"); if (r.ok) { text = await r.text(); show(); } });
$("arrives").addEventListener("change", show);
document.documentElement.dataset.ready = "yes";
