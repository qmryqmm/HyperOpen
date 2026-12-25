// 指纹图标市场二进制解析与元数据校验单元测试
import test from "node:test";
import assert from "node:assert/strict";

import {
  MAX_FOD_ICON_BYTES,
  validateFodIconBinary,
  validateFodIconMeta,
} from "../src/fodValidator.js";

function makePng(width, height) {
  const buf = new Uint8Array(24);
  buf.set([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a], 0);
  buf.set([0x00, 0x00, 0x00, 0x0d], 8);
  buf.set([0x49, 0x48, 0x44, 0x52], 12); // IHDR
  const dv = new DataView(buf.buffer);
  dv.setUint32(16, width, false);
  dv.setUint32(20, height, false);
  return buf;
}

function makeJpeg(width, height) {
  return new Uint8Array([
    0xff, 0xd8, 0xff, 0xe0, 0x00, 0x10,
    0x4a, 0x46, 0x49, 0x46, 0x00, 0x01, 0x01, 0x00, 0x00, 0x01, 0x00, 0x01, 0x00, 0x00,
    0xff, 0xc0, 0x00, 0x11, 0x08,
    (height >> 8) & 0xff, height & 0xff,
    (width >> 8) & 0xff, width & 0xff,
    0x03, 0x01, 0x11, 0x00, 0x02, 0x11, 0x01, 0x03, 0x11, 0x01,
    0xff, 0xd9,
  ]);
}

function makeGif(width, height, frameDelaysCs) {
  const bytes = [
    0x47, 0x49, 0x46, 0x38, 0x39, 0x61, // GIF89a
    width & 0xff, (width >> 8) & 0xff,
    height & 0xff, (height >> 8) & 0xff,
    0x80, 0x00, 0x00, // GCT 2 colors
    0x00, 0x00, 0x00, 0xff, 0xff, 0xff,
  ];
  for (const delayCs of frameDelaysCs) {
    bytes.push(
      0x21, 0xf9, 0x04, 0x00,
      delayCs & 0xff, (delayCs >> 8) & 0xff,
      0x00, 0x00,
      0x2c, 0x00, 0x00, 0x00, 0x00,
      width & 0xff, (width >> 8) & 0xff,
      height & 0xff, (height >> 8) & 0xff,
      0x00,
      0x02, // LZW min code size
      0x02, 0x44, 0x01,
      0x00
    );
  }
  bytes.push(0x3b);
  return new Uint8Array(bytes);
}

function makeAnimatedWebp(width, height, frameDurationsMs) {
  const chunks = [];
  const vp8x = new Uint8Array(18);
  vp8x.set([0x56, 0x50, 0x38, 0x58], 0); // VP8X
  const dvx = new DataView(vp8x.buffer);
  dvx.setUint32(4, 10, true);
  vp8x[8] = 0x02; // animation flag
  const wm1 = width - 1;
  const hm1 = height - 1;
  vp8x[12] = wm1 & 0xff;
  vp8x[13] = (wm1 >> 8) & 0xff;
  vp8x[14] = (wm1 >> 16) & 0xff;
  vp8x[15] = hm1 & 0xff;
  vp8x[16] = (hm1 >> 8) & 0xff;
  vp8x[17] = (hm1 >> 16) & 0xff;
  chunks.push(vp8x);

  const anim = new Uint8Array(14);
  anim.set([0x41, 0x4e, 0x49, 0x4d], 0); // ANIM
  new DataView(anim.buffer).setUint32(4, 6, true);
  chunks.push(anim);

  for (const dur of frameDurationsMs) {
    const anmf = new Uint8Array(24);
    anmf.set([0x41, 0x4e, 0x4d, 0x46], 0); // ANMF
    new DataView(anmf.buffer).setUint32(4, 16, true);
    anmf[20] = dur & 0xff;
    anmf[21] = (dur >> 8) & 0xff;
    anmf[22] = (dur >> 16) & 0xff;
    chunks.push(anmf);
  }

  const totalBody = 4 + chunks.reduce((s, c) => s + c.length, 0);
  const out = new Uint8Array(8 + totalBody);
  out.set([0x52, 0x49, 0x46, 0x46], 0); // RIFF
  new DataView(out.buffer).setUint32(4, totalBody, true);
  out.set([0x57, 0x45, 0x42, 0x50], 8); // WEBP
  let pos = 12;
  for (const c of chunks) {
    out.set(c, pos);
    pos += c.length;
  }
  return out;
}

test("validateFodIconBinary parses PNG, JPEG, GIF, animated GIF, and animated WebP", () => {
  const png = validateFodIconBinary(makePng(128, 128));
  assert.equal(png.mimeType, "image/png");
  assert.equal(png.fileExt, "png");
  assert.equal(png.isAnimated, false);
  assert.equal(png.width, 128);
  assert.equal(png.height, 128);

  const jpg = validateFodIconBinary(makeJpeg(256, 200));
  assert.equal(jpg.mimeType, "image/jpeg");
  assert.equal(jpg.fileExt, "jpg");
  assert.equal(jpg.isAnimated, false);
  assert.equal(jpg.width, 256);
  assert.equal(jpg.height, 200);

  const gifStatic = validateFodIconBinary(makeGif(64, 64, [10]));
  assert.equal(gifStatic.mimeType, "image/gif");
  assert.equal(gifStatic.isAnimated, false);
  assert.equal(gifStatic.frameCount, 1);

  const gifAnim = validateFodIconBinary(makeGif(96, 96, [0, 12, 8]));
  assert.equal(gifAnim.mimeType, "image/gif");
  assert.equal(gifAnim.isAnimated, true);
  assert.equal(gifAnim.frameCount, 3);
  assert.equal(gifAnim.durationMs, 100 + 120 + 80);

  const webpAnim = validateFodIconBinary(makeAnimatedWebp(160, 160, [80, 120, 100]));
  assert.equal(webpAnim.mimeType, "image/webp");
  assert.equal(webpAnim.isAnimated, true);
  assert.equal(webpAnim.width, 160);
  assert.equal(webpAnim.height, 160);
  assert.equal(webpAnim.frameCount, 3);
  assert.equal(webpAnim.durationMs, 300);
});

test("validateFodIconBinary rejects oversized, tiny, huge, and unknown files", () => {
  assert.equal(MAX_FOD_ICON_BYTES, 8 * 1024 * 1024);

  const largePngBase = makePng(128, 128);
  const largePng = new Uint8Array(6 * 1024 * 1024);
  largePng.set(largePngBase);
  const largeRes = validateFodIconBinary(largePng);
  assert.equal(largeRes.mimeType, "image/png");
  assert.equal(largeRes.width, 128);
  assert.equal(largeRes.height, 128);

  assert.throws(() => validateFodIconBinary(new Uint8Array(8)));
  assert.throws(
    () => validateFodIconBinary(new Uint8Array(MAX_FOD_ICON_BYTES + 1)),
    (err) => err.status === 413 && /8 MB/.test(err.message)
  );
  assert.throws(() => validateFodIconBinary(makePng(8, 8)));
  assert.throws(() => validateFodIconBinary(makePng(4096, 512)));
  assert.throws(() => validateFodIconBinary(new TextEncoder().encode("not an image file at all!")));
});

test("validateFodIconMeta ignores legacy scene and clamps recommended params", () => {
  const meta = validateFodIconMeta({
    name: "星环光圈",
    author: "tester",
    scene: "desktop",
    recScale: 9.0,
    recAlpha: 0.01,
    recCropShape: 5,
    recGifPlayMode: -1,
    recGifSpeed: 5.0,
    recGifMaxFps: 99,
  });
  assert.equal("scene" in meta, false);
  assert.equal(meta.recScale, 2.5);
  assert.equal(meta.recAlpha, 0.1);
  assert.equal(meta.recCropShape, 1);
  assert.equal(meta.recGifPlayMode, 0);
  assert.equal(meta.recGifSpeed, 2.0);
  assert.equal(meta.recGifMaxFps, 30);

  const defaults = validateFodIconMeta({ name: "默认参数", author: "tester" });
  assert.equal("scene" in defaults, false);
  assert.equal(defaults.recAlpha, 1.0);
});
