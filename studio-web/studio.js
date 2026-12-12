"use strict";

const byId = id => document.getElementById(id);
const preview = byId("preview");
const controls = [byId("speed"), byId("composition")];
const inputs = Array.from(document.querySelectorAll("input[type=color]"));
const sceneSelect = byId("scene");
const size = byId("size");
const play = byId("play");
let scene;
let time = 8;
let previous = 0;
let frame;
let paused = matchMedia("(prefers-reduced-motion: reduce)").matches;
const colors = () => inputs.map(input => input.value);
const fraction = input => input.valueAsNumber / 100;

function render(target = preview) {
  draw(target, scene, colors(), time, fraction(byId("composition")));
}

function tick(now) {
  if (now - previous >= 1000 / 24) {
    time += Math.min(now - previous, 100) * .002 * fraction(byId("speed"));
    previous = now;
    render();
  }
  frame = requestAnimationFrame(tick);
}

function update() {
  cancelAnimationFrame(frame);
  for (const input of controls) document.querySelector('output[for="' + input.id + '"]').value = input.value + "%";
  play.textContent = paused ? "Play" : "Pause";
  play.disabled = !fraction(byId("speed"));
  render();
  if (!document.hidden && !paused && !play.disabled) frame = requestAnimationFrame(tick);
}

function setScene(index) {
  sceneSelect.selectedIndex = index;
  scene = scenes[index];
  preview.setAttribute("aria-label", scene.name);
  byId("axis").textContent = scene.axis;
  inputs.forEach((input, i) => input.value = scene.colors[i]);
  controls.forEach(input => input.value = 50);
  document.querySelectorAll(".ribbon button").forEach((button, i) => button.setAttribute("aria-pressed", i === index));
  update();
}

function dimensions(canvas, scale) {
  const [width, height] = size.value.split("x").map(Number);
  canvas.width = Math.round(width * scale);
  canvas.height = Math.round(height * scale);
}

function download(canvas, suffix) {
  canvas.toBlob(blob => {
    if (!blob) {
      document.querySelector("[role=status]").textContent = "Image export failed. Try a smaller size.";
      return;
    }
    const link = document.createElement("a");
    link.download = scene.id + suffix + ".png";
    link.href = URL.createObjectURL(blob);
    link.click();
    setTimeout(() => URL.revokeObjectURL(link.href), 30000);
  });
}

scenes.forEach((item, index) => {
  sceneSelect.add(new Option(item.name, item.id));
  const button = document.createElement("button");
  button.setAttribute("aria-label", item.name);
  button.title = item.name;
  const thumbnail = document.createElement("canvas");
  thumbnail.width = 162;
  thumbnail.height = 240;
  draw(thumbnail, item, item.colors, time, .5);
  button.append(thumbnail);
  button.onclick = () => setScene(index);
  document.querySelector(".ribbon").append(button);
});

if (matchMedia("(max-width:740px)").matches) size.value = "1440x3200";
dimensions(preview, .375);
setScene(0);
sceneSelect.onchange = () => setScene(sceneSelect.selectedIndex);
byId("reset").onclick = () => setScene(sceneSelect.selectedIndex);
size.onchange = () => { dimensions(preview, .375); update(); };
play.onclick = () => { paused = !paused; update(); };
document.addEventListener("visibilitychange", update);
for (const input of [...inputs, ...controls]) input.oninput = update;
byId("download").onclick = () => {
  const output = document.createElement("canvas");
  dimensions(output, 1);
  render(output);
  download(output, "");
};

byId("send").onclick = () => {
  const code = qrcode(0, "M");
  code.addData(JSON.stringify(recipe(scene, colors(), ...controls.map(fraction))));
  code.make();
  const canvas = byId("qr");
  const count = code.getModuleCount();
  const unit = 14;
  canvas.width = canvas.height = (count + 8) * unit;
  const c = canvas.getContext("2d");
  c.fillStyle = "white";
  c.fillRect(0, 0, canvas.width, canvas.height);
  c.fillStyle = "black";
  for (let row = 0; row < count; row++) {
    for (let col = 0; col < count; col++) {
      if (code.isDark(row, col)) c.fillRect((col + 4) * unit, (row + 4) * unit, unit, unit);
    }
  }
  document.querySelector("dialog").showModal();
};
byId("saveQR").onclick = () => download(byId("qr"), "-settings");
if (location.protocol !== "file:" && "serviceWorker" in navigator) {
  navigator.serviceWorker.register("./sw.js").catch(() => {
    document.querySelector("[role=status]").textContent = "Offline installation is unavailable in this browser.";
  });
}
