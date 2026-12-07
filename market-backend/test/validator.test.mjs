// validator.js 单元测试：与 Android 端键表一致性、配置规范化与快捷方式校验
import test from "node:test";
import assert from "node:assert/strict";
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";

import {
  ALLOWED_KEY_TYPES,
  APP_UI_SKIP_KEYS,
  MAX_CUSTOM_IMAGE_BYTES,
  RUNTIME_SKIP_KEYS,
  VALID_ACTION_TYPES,
  ValidationError,
  buildShortcutsSearchText,
  normalizeShortcuts,
  validateAndNormalizeConfig,
  validateAuthorDisplayName,
  validateBadgeLabel,
  validateBase64CustomImage,
  validateShortcutEntryType,
  validateUploadMetadata,
} from "../src/validator.js";

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const repoRoot = path.resolve(__dirname, "../..");

function readRepoFile(relPath) {
  return fs.readFileSync(path.join(repoRoot, relPath), "utf8");
}

function makeFakePngBase64(totalBytes = 24) {
  const buf = Buffer.alloc(totalBytes, 0xaa);
  const header = [0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a];
  header.forEach((b, idx) => {
    buf[idx] = b;
  });
  return `base64:${buf.toString("base64")}`;
}

test("Android ConfigBackup.ALLOWED_KEY_TYPES and skip sets match validator.js 1:1", () => {
  const configBackupSrc = readRepoFile(
    "app/src/main/java/io/github/qmryqmm/hyperopen/config/ConfigBackup.java"
  );
  const dePrefsSrc = readRepoFile(
    "app/src/main/java/io/github/qmryqmm/hyperopen/util/DePrefs.java"
  );

  // 提取 static { ... ALLOWED_KEY_TYPES = Collections.unmodifiableMap(m); } 代码块
  const allowBlockMatch = configBackupSrc.match(
    /static\s*\{([\s\S]*?)ALLOWED_KEY_TYPES\s*=\s*Collections\.unmodifiableMap\(m\);/
  );
  assert.ok(allowBlockMatch, "Could not locate ConfigBackup ALLOWED_KEY_TYPES static block");

  const javaAllowed = {};
  for (const match of allowBlockMatch[1].matchAll(/m\.put\("([^"]+)",\s*"([^"]+)"\);/g)) {
    javaAllowed[match[1]] = match[2];
  }

  assert.deepEqual(
    Object.keys(ALLOWED_KEY_TYPES).sort(),
    Object.keys(javaAllowed).sort(),
    "ALLOWED_KEY_TYPES keys diverged between Android ConfigBackup and market-backend validator.js"
  );
  for (const [k, t] of Object.entries(javaAllowed)) {
    assert.equal(ALLOWED_KEY_TYPES[k], t, `Type mismatch for key ${k}`);
  }

  // 提取 APP_UI_SKIP_KEYS 集合
  const appUiMatch = configBackupSrc.match(
    /APP_UI_SKIP_KEYS\s*=\s*new\s+HashSet<>\(Arrays\.asList\(([\s\S]*?)\)\);/
  );
  assert.ok(appUiMatch, "Could not locate ConfigBackup.APP_UI_SKIP_KEYS");
  const javaAppUi = new Set(
    [...appUiMatch[1].matchAll(/"([^"]+)"/g)].map((m) => m[1])
  );
  assert.deepEqual([...APP_UI_SKIP_KEYS].sort(), [...javaAppUi].sort());

  // 提取 RUNTIME_SKIP_KEYS（含 DePrefs.MIGRATION_MARK）
  const runtimeMatch = configBackupSrc.match(
    /RUNTIME_SKIP_KEYS\s*=\s*new\s+HashSet<>\(Arrays\.asList\(([\s\S]*?)\)\);/
  );
  assert.ok(runtimeMatch, "Could not locate ConfigBackup.RUNTIME_SKIP_KEYS");
  const javaRuntime = new Set(
    [...runtimeMatch[1].matchAll(/"([^"]+)"/g)].map((m) => m[1])
  );
  if (runtimeMatch[1].includes("DePrefs.MIGRATION_MARK")) {
    const markMatch = dePrefsSrc.match(/MIGRATION_MARK\s*=\s*"([^"]+)"/);
    assert.ok(markMatch, "Could not locate DePrefs.MIGRATION_MARK");
    javaRuntime.add(markMatch[1]);
  }
  assert.deepEqual([...RUNTIME_SKIP_KEYS].sort(), [...javaRuntime].sort());
});

test("Android ShortcutItem.ACTION_* constants match validator.VALID_ACTION_TYPES 1:1", () => {
  const shortcutSrc = readRepoFile(
    "app/src/main/java/io/github/qmryqmm/hyperopen/model/ShortcutItem.java"
  );
  const javaActions = new Set(
    [...shortcutSrc.matchAll(/public\s+static\s+final\s+String\s+ACTION_\w+\s*=\s*"([^"]+)"/g)].map(
      (m) => m[1]
    )
  );
  assert.ok(javaActions.size >= 10);
  assert.deepEqual([...VALID_ACTION_TYPES].sort(), [...javaActions].sort());
});

test("validateAndNormalizeConfig strips sensitive/UI keys, clamps bounds, and rejects invalid inputs", () => {
  const input = {
    format: "hyperopen-config",
    version: 1,
    appVersion: " 0.70 ",
    shortcuts: [{ id: "ignored", actionType: "APP", actionPayload: "com.test" }],
    values: {
      material_style: { t: "i", v: 1 },
      layout_style: { t: "i", v: 2 },
      icon_size: { t: "i", v: 999 }, // 钳位至 200
      region_diameter: { t: "i", v: 10 }, // 钳位至 60
      haptic_strength: { t: "i", v: 0 }, // 钳位至 1
      default_hint_text_weight: { t: "i", v: 99 }, // 钳位至 3
      max_scale: { t: "f", v: 12.5 }, // 钳位至 5.0
      icon_alpha: { t: "f", v: -0.5 }, // 钳位至 0
      folder_child_direction_offset_deg: { t: "f", v: -999 }, // 钳位至 -360
      disable_ble_unlock_toast: { t: "b", v: true },
      // 必须剔除的敏感/UI/未知键
      shortcuts_json: { t: "s", v: "[]" },
      safety_safe_mode: { t: "b", v: true },
      hook_active: { t: "b", v: true },
      last_real_fod_x: { t: "f", v: 540 },
      ui_style: { t: "i", v: 1 },
      theme_mode: { t: "i", v: 2 },
      unknown_extra_key: { t: "i", v: 123 },
    },
  };

  const res = validateAndNormalizeConfig(JSON.stringify(input));
  assert.equal(res.layoutStyle, 2);
  assert.equal(res.materialStyle, 1);
  assert.equal(res.appVersion, "0.70");
  assert.equal(res.shortcutCount, 0);
  assert.equal(res.hasShortcuts, false);
  assert.equal(res.status, "approved");

  const canonical = JSON.parse(res.jsonBody);
  assert.equal(canonical.shortcuts, undefined);
  assert.equal(canonical.values.shortcuts_json, undefined);
  assert.equal(canonical.values.safety_safe_mode, undefined);
  assert.equal(canonical.values.hook_active, undefined);
  assert.equal(canonical.values.last_real_fod_x, undefined);
  assert.equal(canonical.values.ui_style, undefined);
  assert.equal(canonical.values.unknown_extra_key, undefined);
  assert.equal(canonical.values.icon_size.v, 200);
  assert.equal(canonical.values.region_diameter.v, 60);
  assert.equal(canonical.values.haptic_strength.v, 1);
  assert.equal(canonical.values.default_hint_text_weight.v, 3);
  assert.equal(canonical.values.max_scale.v, 5);
  assert.equal(canonical.values.icon_alpha.v, 0);
  assert.equal(canonical.values.folder_child_direction_offset_deg.v, -360);
  assert.deepEqual(canonical.values.disable_ble_unlock_toast, { t: "b", v: true });

  // 异常输入校验
  assert.throws(() => validateAndNormalizeConfig(""), ValidationError);
  assert.throws(() => validateAndNormalizeConfig("{bad json"), ValidationError);
  assert.throws(
    () => validateAndNormalizeConfig({ format: "other", version: 1, values: { icon_size: { t: "i", v: 60 } } }),
    ValidationError
  );
  assert.throws(
    () => validateAndNormalizeConfig({ format: "hyperopen-config", version: 99, values: { icon_size: { t: "i", v: 60 } } }),
    ValidationError
  );
  assert.throws(
    () => validateAndNormalizeConfig({ format: "hyperopen-config", version: 1, values: {} }),
    ValidationError
  );
  assert.throws(
    () =>
      validateAndNormalizeConfig({
        format: "hyperopen-config",
        version: 1,
        values: { icon_size: { t: "b", v: true } },
      }),
    ValidationError
  );
});

test("normalizeShortcuts handles folders, offset zeroing, risk flags, and custom base64 images", () => {
  const pngUri = makeFakePngBase64(32);
  const raw = [
    {
      id: "safe_app",
      title: "相机",
      actionType: "APP",
      actionPayload: "com.android.camera",
      iconGlyph: pngUri,
      customOffsetX: 12.5,
      customOffsetY: -8.25,
    },
    {
      id: "folder_1",
      title: "运维工具",
      actionType: "FOLDER",
      actionPayload: JSON.stringify([
        {
          id: "root_sh",
          title: "清理",
          actionType: "SHELL",
          actionPayload: "echo ok",
          shellUseRoot: true,
        },
        {
          id: "clone_app",
          title: "微信分身",
          actionType: "APP",
          actionPayload: "com.tencent.mm",
          userId: 999,
        },
      ]),
    },
  ];

  const normalized = normalizeShortcuts(raw, { forceZeroOffsets: true });
  assert.equal(normalized.shortcutCount, 2);
  assert.equal(normalized.totalShortcutCount, 4);
  assert.equal(normalized.folderCount, 1);
  assert.equal(normalized.customImageCount, 1);
  assert.equal(normalized.hasRootRisk, true);
  assert.equal(normalized.riskSummary.length, 2);
  assert.equal(normalized.items[0].customOffsetX, 0);
  assert.equal(normalized.items[0].customOffsetY, 0);

  // 禁止文件夹嵌套文件夹
  assert.throws(
    () =>
      normalizeShortcuts([
        {
          title: "外层",
          actionType: "FOLDER",
          actionPayload: JSON.stringify([{ title: "内层", actionType: "FOLDER", actionPayload: "[]" }]),
        },
      ]),
    ValidationError
  );

  // 不支持的动作类型应抛出校验异常
  assert.throws(
    () => normalizeShortcuts([{ title: "未知", actionType: "UNKNOWN_ACTION", actionPayload: "" }]),
    ValidationError
  );

  // 图片魔数与大小上限校验
  const okImg = validateBase64CustomImage(pngUri, "item", "iconGlyph");
  assert.equal(okImg.mimeType, "image/png");

  assert.throws(
    () => validateBase64CustomImage(`base64:${Buffer.from("not-an-image-bytes").toString("base64")}`, "item", "iconGlyph"),
    ValidationError
  );
  const oversize = Buffer.alloc(MAX_CUSTOM_IMAGE_BYTES + 8, 0);
  oversize[0] = 0x89;
  oversize[1] = 0x50;
  oversize[2] = 0x4e;
  oversize[3] = 0x47;
  assert.throws(
    () => validateBase64CustomImage(`base64:${oversize.toString("base64")}`, "item", "iconGlyph"),
    ValidationError
  );
});

test("metadata validation and search text exclude base64 blobs", () => {
  const author = validateAuthorDisplayName("  HyperAuthor  ");
  assert.equal(author.displayName, "HyperAuthor");
  assert.equal(author.normalizedName, "hyperauthor");
  assert.throws(() => validateAuthorDisplayName("bad\nname"), ValidationError);
  assert.throws(() => validateBadgeLabel("a".repeat(25)), ValidationError);
  assert.equal(validateShortcutEntryType(undefined), "pack");
  assert.equal(validateShortcutEntryType("SINGLE"), "single");
  assert.throws(() => validateShortcutEntryType("invalid"), ValidationError);

  const meta = validateUploadMetadata({
    name: "测试配置",
    description: "简介",
    author: "作者",
    tags: ["蜂窝", " 蜂窝 ", "柔光"],
    minAppVersionCode: 70,
    appVersion: "0.70",
  });
  assert.deepEqual(meta.tags, ["蜂窝", "柔光"]);
  assert.equal(meta.minAppVersionCode, 70);

  const searchText = buildShortcutsSearchText([
    {
      title: "微信扫码",
      subtitle: "快速支付",
      actionType: "INTENT_URI",
      actionPayload: "weixin://scanqrcode",
      iconPackage: makeFakePngBase64(24),
      iconGlyph: "remix:qr-scan-2-line",
    },
  ]);
  assert.ok(searchText.includes("微信扫码"));
  assert.ok(searchText.includes("INTENT_URI"));
  assert.ok(!searchText.includes("base64:"), "Search text must not include base64 payload");
});

test("SHORTCUT action type validates spec, flags pinned portability, and indexes search tokens", () => {
  const normalized = normalizeShortcuts([
    {
      title: "云闪付扫一扫",
      actionType: "SHORTCUT",
      actionPayload: JSON.stringify({
        packageName: "com.unionpay",
        shortcutId: "scan001",
        label: "扫一扫",
        kind: "pinned",
      }),
    },
  ]);

  assert.equal(normalized.items.length, 1);
  assert.equal(normalized.items[0].actionType, "SHORTCUT");
  assert.equal(normalized.riskSummary.length, 1);
  assert.ok(normalized.riskSummary[0].reason.includes("桌面固定快捷方式"));

  assert.throws(
    () =>
      normalizeShortcuts([
        {
          title: "损坏",
          actionType: "SHORTCUT",
          actionPayload: "{bad-json",
        },
      ]),
    ValidationError
  );

  const searchText = buildShortcutsSearchText(normalized.items);
  assert.ok(searchText.includes("com.unionpay"));
  assert.ok(searchText.includes("scan001"));
  assert.ok(searchText.includes("扫一扫"));
});
