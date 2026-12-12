const { test } = require("node:test");
const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");
const vm = require("node:vm");
const qrcode = require("./qrcode.js");
const read = file => fs.readFileSync(path.join(__dirname, file), "utf8");
const sceneSource = read("scenes.js");
const { scenes, recipe, draw } = vm.runInNewContext(sceneSource + "\n;({ scenes, recipe, draw })");

test("every recipe uses Android IDs and three signed opaque colors", () => {
  const catalog = read("../app/src/main/java/dev/sush/phosphor/model/WallpaperModels.kt");
  const archive = read("../app/src/main/java/dev/sush/phosphor/ui/LookArchive.kt");
  assert.equal(scenes.length, 5);
  for (const scene of scenes) {
    const item = recipe(scene, scene.colors, .35, .8);
    assert.ok(archive.includes('FORMAT = "' + item.format + '"'));
    assert.ok(catalog.includes('"' + item.settings.presetId + '"'));
    assert.equal(item.settings.palette, "CUSTOM");
    assert.equal(item.settings.customColors.length, 3);
    item.settings.customColors.forEach((argb, index) => {
      assert.equal(argb >>> 24, 255);
      assert.equal((argb & 0xffffff), parseInt(scene.colors[index].slice(1), 16));
    });
    const code = qrcode(0, "M");
    code.addData(JSON.stringify(item));
    code.make();
    assert.ok(code.getModuleCount() > 21);
  }
});

test("portrait and desktop rendering use finite coordinates at both slider limits", () => {
  const gradient = { addColorStop() {} };
  let commands = 0;
  function command(...args) {
    commands++;
    for (const arg of args) if (typeof arg === "number") assert.ok(Number.isFinite(arg));
    return gradient;
  }
  const c = Object.fromEntries(["save", "restore", "setTransform", "fillRect", "translate", "scale",
    "createRadialGradient", "createLinearGradient", "beginPath", "arc", "moveTo", "lineTo", "stroke",
    "fill", "closePath", "drawImage"].map(name => [name, command]));
  for (const scene of scenes) {
    for (const [width, height] of [[1440, 3200], [3840, 2160]]) {
      for (const limit of [0, 1]) {
        commands = 0;
        draw({ width, height, getContext: () => c }, scene, scene.colors, 8, limit);
        assert.ok(commands > 200);
      }
    }
  }
});

test("offline cache includes local page assets, font and install icons", () => {
  const files = vm.runInNewContext(read("sw.js") + "\n;files", {
    self: { registration: { scope: "https://example.org/studio/" }, addEventListener() {} }
  });
  for (const file of files) assert.ok(fs.existsSync(path.join(__dirname, file)), file);
  const manifest = JSON.parse(read("manifest.webmanifest"));
  const index = read("index.html");
  for (const [, file] of index.matchAll(/(?:src|href)="([^"]+)"/g)) assert.ok(files.includes(file), file);
  assert.ok(files.includes(manifest.start_url));
  assert.ok(files.includes("./bricolage_grotesque.ttf"));
  for (const icon of manifest.icons) {
    assert.ok(files.includes(icon.src));
    const png = fs.readFileSync(path.join(__dirname, icon.src));
    assert.equal(icon.sizes, png.readUInt32BE(16) + "x" + png.readUInt32BE(20));
  }
  new vm.Script(read("studio.js"));
});
