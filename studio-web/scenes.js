"use strict";

const scenes = [
  { id: "orbit-exposure", name: "Long exposure", axis: "Horizon height", colors: ["#010308", "#559dff", "#ff5933"] },
  { id: "orbit-starfall", name: "Starfall", axis: "Meteor angle", colors: ["#010417", "#7296ff", "#ffb88b"] },
  { id: "aurora-solstice", name: "Solstice", axis: "Ray spread", colors: ["#0d0820", "#e74a94", "#ff9c43"] },
  { id: "orbit-threshold", name: "Threshold", axis: "Bowl height", colors: ["#010207", "#73aafa", "#ff6a4b"] },
  { id: "texture-basalt", name: "Basalt", axis: "Light direction", colors: ["#02060b", "#54c9d5", "#ff7844"] }
];

function recipe(scene, colors, speed, composition) {
  return {
    format: "phosphor/1",
    name: scene.name,
    settings: {
      presetId: scene.id, speed, composition, liveColors: false, palette: "CUSTOM",
      customColors: colors.map(hex => parseInt(hex.slice(1), 16) | 0xff000000),
      customColorCount: 3
    }
  };
}

function draw(canvas, scene, colors, time, composition) {
  const c = canvas.getContext("2d");
  const [base, cool, warm] = colors;
  const w = 900 * canvas.width / canvas.height;
  const x = w / 2;
  let seed = 7919;
  const random = () => ((seed = Math.imul(seed, 1664525) + 1013904223 >>> 0) / 4294967296);
  c.setTransform(canvas.height / 900, 0, 0, canvas.height / 900, 0, 0);
  c.globalAlpha = 1;
  c.fillStyle = base;
  c.fillRect(0, 0, w, 900);

  function glow(cx, cy, rx, ry, color, alpha) {
    c.save();
    c.translate(cx, cy);
    c.scale(rx, ry);
    const halo = c.createRadialGradient(0, 0, 0, 0, 0, 1);
    halo.addColorStop(0, color);
    halo.addColorStop(.45, color + "50");
    halo.addColorStop(1, color + "00");
    c.fillStyle = halo;
    c.globalAlpha = alpha;
    c.fillRect(-1, -1, 2, 2);
    c.restore();
  }
  function line(ax, ay, bx, by, color, alpha, thickness) {
    c.beginPath();
    c.moveTo(ax, ay);
    c.lineTo(bx, by);
    c.strokeStyle = color;
    c.lineWidth = thickness;
    c.globalAlpha = alpha;
    c.stroke();
  }
  function ridge(y, amplitude, alpha, light) {
    c.beginPath();
    c.moveTo(0, 900);
    let noise = 0;
    const phase = random() * 30;
    for (let i = 0; i <= w + 3; i += 3) {
      noise = noise * .92 + (random() - .5) * .11;
      const shape = .48 + .17 * Math.sin(i / 51 + phase) + .12 * Math.cos(i / 21 + phase) + noise;
      c.lineTo(i, y - amplitude * (shape + Math.abs(i - x) / w));
    }
    c.lineTo(w + 3, 900);
    c.globalAlpha = alpha;
    c.fillStyle = base;
    c.fill();
    c.globalAlpha = .24;
    c.strokeStyle = light;
    c.lineWidth = 1;
    c.stroke();
  }

  if (scene.id === "texture-basalt") {
    const light = w * composition + 85 * Math.sin(time * .29);
    glow(light, 430, w * .8, 620, cool, .4);
    for (let layer = 0; layer < 7; layer++) {
      for (let i = -120; i < w + 150; i += 82) {
        const start = i + random() * 14;
        const top = 390 + layer * 128 - 610 * Math.abs(start / w - .5) + random() * 90;
        const hue = start > light ? warm : cool;
        const brightness = (.25 + .7 * random()) * Math.exp(-Math.abs(start - light) / 370);
        const slope = (start - x) * .09;
        const vertices = [[start, top], [start + 44, top - 21], [start + 93, top + 6],
          [start + 64, top + 44], [start + 5, top + 29]];
        for (const face of [[vertices[4], vertices[3]], [vertices[3], vertices[2]], vertices]) {
          const points = face.length === 2 ? [...face, ...face.slice().reverse().map(([a,b]) => [a + slope,b + 285])] : face;
          c.beginPath();
          points.forEach(([a,b]) => c.lineTo(a,b));
          c.closePath();
          c.fillStyle = base;
          c.globalAlpha = 1;
          c.fill();
          const gradient = c.createLinearGradient(start, top - 25, start + 26, top + 165);
          gradient.addColorStop(0, hue);
          gradient.addColorStop(1, base);
          c.fillStyle = gradient;
          c.globalAlpha = brightness * (face === vertices ? .9 : face[0] === vertices[4] ? .19 : .48);
          c.fill();
          c.strokeStyle = hue;
          c.lineWidth = .65;
          c.stroke();
        }
      }
    }
    return;
  }
  const horizon = scene.id === "orbit-exposure" ? 785 - composition * 260 : 640;
  glow(x, horizon, w * .7, 475, cool, .25);
  if (scene.id === "aurora-solstice") {
    const sun = x + Math.sin(time * .18) * 26;
    glow(sun, 570, w, 480, cool, .8);
    for (let i = 0; i < 148; i++) {
      const angle = (random() - .5) * (.36 + composition * 2.65) + Math.sin(time * .13 + i) * .035;
      const length = 140 + random() * 570;
      const a = sun + Math.sin(angle) * length;
      const b = 580 - Math.cos(angle) * length;
      const beam = c.createLinearGradient(sun, 580, a, b);
      beam.addColorStop(0, i % 3 ? warm : cool);
      beam.addColorStop(1, cool + "00");
      line(sun, 580, a, b, beam, .12, 1 + random() * 15);
    }
    glow(sun, 580, 390, 315, warm, .95);
    glow(sun, 580, w * .7, 30, warm, .8);
    c.beginPath();
    c.arc(sun, 578, 61, 0, Math.PI * 2);
    c.fillStyle = "#fff2d6";
    c.globalAlpha = .98;
    c.fill();
    for (let i = 0; i < 9; i++) ridge(665 + i * 35, 115 + i * 7, .34 + i * .075, warm);
    return;
  }
  if (scene.id === "orbit-threshold") {
    const height = 155 + 372 * composition;
    glow(x, horizon, w * .62, 155, warm, .75);
    glow(x, horizon, w * .7, 7, warm, 1);
    for (let i = 0; i < 6400; i++) {
      const t = random();
      const angle = i * 2.39996 + time * .12 + t * 4;
      const radius = Math.sqrt(t) * Math.min(w * .58, 605);
      const px = x + radius * Math.cos(angle);
      const py = horizon - t * height + Math.sin(angle) * radius * .14 + 4 * Math.sin(time + t * 13);
      c.fillStyle = t < .28 ? warm : cool;
      c.globalAlpha = .14 + .8 * random();
      c.fillRect(px, py, 1.8, 1.8);
      if (i % 3 === 0) {
        c.globalAlpha *= .32;
        c.fillRect(px, horizon * 2 - py, 1, 1);
      }
    }
    return;
  }
  if (scene.id === "orbit-exposure") {
    const pole = horizon * .53;
    for (let i = 0; i < 1890; i++) {
      const radius = 9 + random() * Math.hypot(x, 490);
      const angle = random() * 6.283 + time * .052;
      c.beginPath();
      c.arc(x, pole, radius, angle, angle + .04 + random() * .75);
      c.strokeStyle = i % 9 === 0 ? warm : i % 5 === 0 ? "#edf3ff" : cool;
      c.globalAlpha = .05 + Math.pow(random(), 4) * .74;
      c.lineWidth = .4 + random();
      c.stroke();
    }
    glow(x, horizon - 60, w * .58, 145, warm, .76);
    ridge(horizon, 158, .96, cool);
    ridge(horizon + 32, 117, 1, warm);
    const scale = canvas.height / 900;
    for (let y = horizon; y < 900; y += 2) {
      const offset = Math.sin(y * .72 + time * .7) * (y - horizon) * .04;
      c.globalAlpha = .26 + .52 * random();
      c.drawImage(canvas, 0, (horizon * 2 - y) * scale, canvas.width, 2 * scale, offset, y, w, 2);
    }
    return;
  }
  for (let i = 0; i < 17; i++) glow(x + (i - 8) * 38, 329 - i * 15, 157, 225, cool, .07);
  for (let i = 0; i < 5500; i++) {
    const px = random() * w;
    const py = i % 2 ? 270 - (px - x) * .58 + (random() + random() - 1) * 235 : random() * 860;
    const size = .45 + Math.pow(random(), 6) * 1.9;
    c.globalAlpha = .46 + .36 * Math.sin(i * 5 + time + px / 80);
    c.fillStyle = i % 10 ? "#edf3ff" : warm;
    c.fillRect(px, py, size, size);
  }
  for (let i = 0; i < 8; i++) {
    const phase = (time * (.08 + random() * .14) + random()) % 1;
    const slope = .18 + composition * 1.4;
    const a = random() * w + (phase - .5) * 850 * slope;
    const b = phase * 850 - 50;
    const tail = c.createLinearGradient(a, b, a - slope * 175, b - 175);
    tail.addColorStop(0, "#fff");
    tail.addColorStop(.13, warm);
    tail.addColorStop(1, warm + "00");
    line(a, b, a - slope * 175, b - 175, tail, .92, 1.65);
    glow(a, b, 15, 15, warm, .84);
  }
  glow(x, 750, w, 198, warm, .53);
  ridge(820, 185, .87, cool);
  ridge(914, 235, 1, warm);
}
