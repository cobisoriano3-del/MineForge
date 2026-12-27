(function (root) {
  "use strict";

  var JSZipRef = root.JSZip || (typeof require === "function" ? require("./jszip.min.js") : null);

  var SHARED_REGISTRY_FILES = new Set([
    "blocks.json",
    "textures/item_texture.json",
    "textures/terrain_texture.json",
    "textures/flipbook_textures.json",
    "sounds.json",
    "sounds/sound_definitions.json",
    "biomes_client.json",
    "ui/_ui_defs.json",
    "ui/_global_variables.json",
    "texts/languages.json"
  ]);

  var CRC32_TABLE = (function () {
    var table = new Uint32Array(256);
    for (var i = 0; i < 256; i++) {
      var c = i;
      for (var k = 0; k < 8; k++) {
        c = (c & 1) ? (0xedb88320 ^ (c >>> 1)) : (c >>> 1);
      }
      table[i] = c >>> 0;
    }
    return table;
  })();

  function computeCrc32(uint8) {
    var crc = 0xffffffff;
    for (var i = 0; i < uint8.length; i++) {
      crc = CRC32_TABLE[(crc ^ uint8[i]) & 0xff] ^ (crc >>> 8);
    }
    return (crc ^ 0xffffffff) >>> 0;
  }

  function generateUuidV4() {
    if (root.crypto && typeof root.crypto.randomUUID === "function") {
      return root.crypto.randomUUID();
    }
    var bytes = new Uint8Array(16);
    if (root.crypto && typeof root.crypto.getRandomValues === "function") {
      root.crypto.getRandomValues(bytes);
    } else {
      for (var i = 0; i < 16; i++) {
        bytes[i] = Math.floor(Math.random() * 256);
      }
    }
    bytes[6] = (bytes[6] & 0x0f) | 0x40;
    bytes[8] = (bytes[8] & 0x3f) | 0x80;
    var hex = [];
    for (var j = 0; j < 16; j++) {
      hex.push((bytes[j] + 0x100).toString(16).substring(1));
    }
    return (
      hex.slice(0, 4).join("") + "-" +
      hex.slice(4, 6).join("") + "-" +
      hex.slice(6, 8).join("") + "-" +
      hex.slice(8, 10).join("") + "-" +
      hex.slice(10, 16).join("")
    );
  }

  function normalizePath(p) {
    return String(p || "")
      .replace(/\\/g, "/")
      .replace(/^\/+/, "")
      .replace(/\/+/g, "/");
  }

  function isIgnoredZipEntry(path) {
    var lower = path.toLowerCase();
    return (
      !lower ||
      lower.indexOf("__macosx/") === 0 ||
      lower.endsWith("/.ds_store") ||
      lower === ".ds_store" ||
      lower.endsWith("/thumbs.db") ||
      lower === "thumbs.db"
    );
  }

  function sanitizePackSlug(name, index) {
    var slug = String(name || ("pack_" + (index + 1)))
      .toLowerCase()
      .replace(/[^a-z0-9]+/g, "_")
      .replace(/^_+|_+$/g, "")
      .slice(0, 20);
    return slug ? slug + "_p" + (index + 1) : "pack_" + (index + 1);
  }

  function sanitizeNamespacePrefix(name, index) {
    var slug = String(name || ("p" + (index + 1)))
      .toLowerCase()
      .replace(/[^a-z0-9]+/g, "")
      .slice(0, 10);
    return (slug || "pack") + (index + 1);
  }

  /**
   * String-aware JSONC sanitizer: strips UTF-8 BOM, // comments, /* comments * /, and trailing commas.
   */
  function sanitizeJsonc(rawText) {
    var text = String(rawText || "");
    var modified = false;
    if (text.charCodeAt(0) === 0xfeff) {
      text = text.slice(1);
      modified = true;
    }

    var out = [];
    var inString = false;
    var escaped = false;
    var len = text.length;

    for (var i = 0; i < len; i++) {
      var ch = text[i];
      var next = i + 1 < len ? text[i + 1] : "";

      if (inString) {
        if (escaped) {
          out.push(ch);
          escaped = false;
        } else if (ch === "\\") {
          out.push(ch);
          escaped = true;
        } else if (ch === "\"") {
          out.push(ch);
          inString = false;
        } else if (ch === "\n" || ch === "\r") {
          // Escape literal newline inside malformed JSON strings
          out.push(ch === "\n" ? "\\n" : "\\r");
          modified = true;
        } else {
          out.push(ch);
        }
        continue;
      }

      if (ch === "\"") {
        inString = true;
        out.push(ch);
      } else if (ch === "/" && next === "/") {
        modified = true;
        i += 2;
        while (i < len && text[i] !== "\n") {
          i++;
        }
        if (i < len && text[i] === "\n") {
          out.push("\n");
        }
      } else if (ch === "/" && next === "*") {
        modified = true;
        i += 2;
        while (i < len - 1 && !(text[i] === "*" && text[i + 1] === "/")) {
          if (text[i] === "\n") out.push("\n");
          i++;
        }
        i++; // skip '/'
      } else {
        out.push(ch);
      }
    }

    // Remove trailing commas before } or ] outside strings
    var pass1 = out.join("");
    var pass2Out = [];
    inString = false;
    escaped = false;
    for (var j = 0; j < pass1.length; j++) {
      var c = pass1[j];
      if (inString) {
        pass2Out.push(c);
        if (escaped) {
          escaped = false;
        } else if (c === "\\") {
          escaped = true;
        } else if (c === "\"") {
          inString = false;
        }
        continue;
      }
      if (c === "\"") {
        inString = true;
        pass2Out.push(c);
        continue;
      }
      if (c === ",") {
        var k = j + 1;
        while (k < pass1.length && /\s/.test(pass1[k])) {
          k++;
        }
        if (k < pass1.length && (pass1[k] === "}" || pass1[k] === "]")) {
          modified = true;
          continue; // drop trailing comma
        }
      }
      pass2Out.push(c);
    }

    return {
      text: pass2Out.join(""),
      wasSanitized: modified
    };
  }

  function tryParseJsonc(rawText) {
    try {
      return { ok: true, value: JSON.parse(rawText), wasSanitized: false, error: null };
    } catch (_ignored) {
      var cleaned = sanitizeJsonc(rawText);
      try {
        return {
          ok: true,
          value: JSON.parse(cleaned.text),
          wasSanitized: cleaned.wasSanitized,
          error: null
        };
      } catch (err) {
        return {
          ok: false,
          value: null,
          wasSanitized: false,
          error: err && err.message ? err.message : "Invalid JSON"
        };
      }
    }
  }

  function normalizeVersionTuple(v) {
    if (Array.isArray(v)) {
      var a = parseInt(v[0], 10);
      var b = parseInt(v[1], 10);
      var c = parseInt(v[2], 10);
      return [
        isNaN(a) ? 1 : a,
        isNaN(b) ? 0 : b,
        isNaN(c) ? 0 : c
      ];
    }
    if (typeof v === "string") {
      var parts = v.trim().split(/[^0-9]+/).filter(Boolean);
      return [
        parseInt(parts[0] || "1", 10) || 1,
        parseInt(parts[1] || "0", 10) || 0,
        parseInt(parts[2] || "0", 10) || 0
      ];
    }
    return [1, 20, 80];
  }

  function compareVersions(a, b) {
    var va = normalizeVersionTuple(a);
    var vb = normalizeVersionTuple(b);
    for (var i = 0; i < 3; i++) {
      if (va[i] !== vb[i]) return va[i] - vb[i];
    }
    return 0;
  }

  function formatVersionTuple(v) {
    var t = normalizeVersionTuple(v);
    return t[0] + "." + t[1] + "." + t[2];
  }

  function parseSemverString(ver) {
    if (typeof ver !== "string") return null;
    var m = ver.trim().match(/^(\d+)\.(\d+)\.(\d+)(?:-(.+))?$/);
    if (!m) return null;
    return {
      major: parseInt(m[1], 10),
      minor: parseInt(m[2], 10),
      patch: parseInt(m[3], 10),
      prerelease: m[4] || null,
      raw: ver.trim()
    };
  }

  function classifySubpackFromManifest(manifest) {
    if (!manifest || !Array.isArray(manifest.modules)) return "UNKNOWN";
    var hasData = false;
    var hasScript = false;
    var hasResources = false;
    var hasSkin = false;
    var hasWorld = false;

    for (var i = 0; i < manifest.modules.length; i++) {
      var t = String((manifest.modules[i] && manifest.modules[i].type) || "").toLowerCase();
      if (t === "data") hasData = true;
      else if (t === "script" || t === "javascript") hasScript = true;
      else if (t === "resources") hasResources = true;
      else if (t === "skin_pack") hasSkin = true;
      else if (t === "world_template") hasWorld = true;
    }

    if (hasWorld) return "WORLD_TEMPLATE";
    if (hasSkin && !hasData && !hasResources) return "SKIN_PACK";
    if (hasData || hasScript) return "BP";
    if (hasResources) return "RP";
    return "UNKNOWN";
  }

  function uint8ToBase64(uint8) {
    var chunkSize = 0x8000;
    var parts = [];
    for (var i = 0; i < uint8.length; i += chunkSize) {
      var slice = uint8.subarray(i, Math.min(i + chunkSize, uint8.length));
      parts.push(String.fromCharCode.apply(null, slice));
    }
    if (typeof btoa === "function") {
      return btoa(parts.join(""));
    }
    return Buffer.from(uint8).toString("base64");
  }

  function base64ToUint8(b64) {
    if (typeof atob === "function") {
      var bin = atob(b64);
      var out = new Uint8Array(bin.length);
      for (var i = 0; i < bin.length; i++) {
        out[i] = bin.charCodeAt(i);
      }
      return out;
    }
    return new Uint8Array(Buffer.from(b64, "base64"));
  }

  function mimeFromImagePath(path) {
    var lower = String(path || "").toLowerCase();
    if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) return "image/jpeg";
    if (lower.endsWith(".webp")) return "image/webp";
    if (lower.endsWith(".tga")) return "image/x-tga";
    return "image/png";
  }

  function isPreviewableImage(path) {
    var lower = String(path || "").toLowerCase();
    return lower.endsWith(".png") || lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".webp");
  }

  function isTextLikePath(path) {
    var lower = String(path || "").toLowerCase();
    return (
      lower.endsWith(".json") ||
      lower.endsWith(".lang") ||
      lower.endsWith(".js") ||
      lower.endsWith(".mjs") ||
      lower.endsWith(".ts") ||
      lower.endsWith(".txt") ||
      lower.endsWith(".mcfunction") ||
      lower.endsWith(".material")
    );
  }

  /**
   * Discovers all Bedrock sub-packs (BP / RP / SKIN_PACK / WORLD_TEMPLATE) inside a ZIP buffer,
   * supporting root manifest, wrapped single folders, multi-folder .mcaddon, and nested .mcpack archives.
   */
  async function extractSubpacksFromBuffer(arrayBuffer, packDescriptor, packIndex) {
    if (!JSZipRef) throw new Error("JSZip library is not loaded.");
    var rootZip = await JSZipRef.loadAsync(arrayBuffer);
    var discovered = [];
    var warnings = [];
    var totalUncompressed = 0;

    async function inspectZipInstance(zipObj, prefixHint) {
      var manifestPaths = [];
      var nestedArchivePaths = [];

      zipObj.forEach(function (relPath, entry) {
        if (entry.dir) return;
        var norm = normalizePath(relPath);
        if (isIgnoredZipEntry(norm)) return;
        var lower = norm.toLowerCase();
        if (lower === "manifest.json" || lower.endsWith("/manifest.json")) {
          manifestPaths.push(norm);
        } else if (lower.endsWith(".mcpack") || lower.endsWith(".zip")) {
          nestedArchivePaths.push(norm);
        }
      });

      // Unpack nested .mcpack / .zip files found inside .mcaddon archives
      for (var n = 0; n < nestedArchivePaths.length; n++) {
        var nestedPath = nestedArchivePaths[n];
        try {
          var nestedBuf = await zipObj.file(nestedPath).async("uint8array");
          var nestedZip = await JSZipRef.loadAsync(nestedBuf);
          await inspectZipInstance(nestedZip, prefixHint + "/" + nestedPath);
        } catch (err) {
          warnings.push("Skipped unreadable nested archive '" + nestedPath + "': " + (err && err.message ? err.message : "corrupt zip"));
        }
      }

      if (manifestPaths.length === 0) {
        return;
      }

      // Sort shortest first so outer manifests are discovered before subpack manifests
      manifestPaths.sort(function (a, b) {
        return a.length - b.length;
      });

      // Exclude manifest.json inside subpacks/<tier>/ folders that belong to an owning root pack
      var owningRoots = [];
      for (var m = 0; m < manifestPaths.length; m++) {
        var mp = manifestPaths[m];
        var rootDir = mp === "manifest.json" ? "" : mp.slice(0, mp.length - "manifest.json".length);
        var isSubpackManifest = owningRoots.some(function (owner) {
          return (
            mp.toLowerCase().indexOf((owner + "subpacks/").toLowerCase()) === 0
          );
        });
        if (!isSubpackManifest) {
          owningRoots.push(rootDir);
        }
      }

      for (var r = 0; r < owningRoots.length; r++) {
        var subRoot = owningRoots[r];
        var manifestFullPath = subRoot + "manifest.json";
        var manifestEntry = zipObj.file(manifestFullPath);
        if (!manifestEntry) continue;
        var manifestText = await manifestEntry.async("string");
        var parsedManifest = tryParseJsonc(manifestText);
        if (!parsedManifest.ok || !parsedManifest.value) {
          warnings.push("Invalid manifest.json in '" + packDescriptor.name + "' (" + manifestFullPath + "): " + parsedManifest.error);
          continue;
        }
        var manifestJson = parsedManifest.value;
        var subType = classifySubpackFromManifest(manifestJson);
        if (subType === "WORLD_TEMPLATE") {
          warnings.push("'" + packDescriptor.name + "' contains a World Template (" + manifestFullPath + ") which cannot be converted into an addon.");
          continue;
        }

        var files = new Map();
        var promises = [];
        zipObj.forEach(function (entryPath, zipEntry) {
          if (zipEntry.dir) return;
          var norm = normalizePath(entryPath);
          if (isIgnoredZipEntry(norm)) return;
          if (subRoot && norm.indexOf(subRoot) !== 0) return;
          var rel = subRoot ? norm.slice(subRoot.length) : norm;
          if (!rel) return;
          // Ignore nested archives already processed
          var relLower = rel.toLowerCase();
          if (relLower.endsWith(".mcpack") || relLower.endsWith(".zip")) return;

          promises.push(
            zipEntry.async("uint8array").then(function (bytes) {
              totalUncompressed += bytes.length;
              files.set(rel, {
                relPath: rel,
                lowerPath: rel.toLowerCase(),
                bytes: bytes,
                size: bytes.length,
                crc32: computeCrc32(bytes),
                textCache: null
              });
            })
          );
        });
        await Promise.all(promises);

        var iconDataUri = null;
        var iconEntry = files.get("pack_icon.png") || findCaseInsensitiveFile(files, "pack_icon.png");
        if (iconEntry && iconEntry.bytes.length <= 512 * 1024) {
          iconDataUri = "data:image/png;base64," + uint8ToBase64(iconEntry.bytes);
        }

        var header = manifestJson.header || {};
        var minEngine = normalizeVersionTuple(header.min_engine_version || [1, 20, 80]);
        var deps = Array.isArray(manifestJson.dependencies) ? manifestJson.dependencies : [];
        var scriptDeps = [];
        for (var d = 0; d < deps.length; d++) {
          var dep = deps[d];
          if (dep && typeof dep.module_name === "string" && dep.module_name.indexOf("@minecraft/") === 0) {
            scriptDeps.push({
              moduleName: dep.module_name,
              version: String(dep.version || "1.0.0")
            });
          }
        }
        var scriptEntry = null;
        if (Array.isArray(manifestJson.modules)) {
          for (var modIdx = 0; modIdx < manifestJson.modules.length; modIdx++) {
            var mod = manifestJson.modules[modIdx];
            if (mod && (mod.type === "script" || mod.type === "javascript") && mod.entry) {
              scriptEntry = normalizePath(mod.entry);
            }
          }
        }

        var subSeq = discovered.length;
        var baseSlug = sanitizePackSlug(packDescriptor.name, packIndex);
        var baseNsPrefix = sanitizeNamespacePrefix(packDescriptor.name, packIndex);
        discovered.push({
          packIndex: packIndex,
          packName: packDescriptor.name,
          slug: subSeq > 0 ? (baseSlug + "_s" + (subSeq + 1)) : baseSlug,
          nsPrefix: subSeq > 0 ? (baseNsPrefix + "s" + (subSeq + 1)) : baseNsPrefix,
          subpackId: sanitizePackSlug(header.name || packDescriptor.name, packIndex) + "_" + (subSeq + 1),
          type: subType === "SKIN_PACK" ? "RP" : subType,
          originalRole: subType,
          manifest: manifestJson,
          manifestSanitized: parsedManifest.wasSanitized,
          headerName: String(header.name || packDescriptor.name || "Merged Pack"),
          headerUuid: String(header.uuid || ""),
          minEngineVersion: minEngine,
          capabilities: Array.isArray(manifestJson.capabilities) ? manifestJson.capabilities.slice() : [],
          scriptEntry: scriptEntry,
          scriptDeps: scriptDeps,
          iconDataUri: iconDataUri,
          files: files
        });
      }
    }

    await inspectZipInstance(rootZip, packDescriptor.name);

    return {
      subpacks: discovered,
      warnings: warnings,
      uncompressedBytes: totalUncompressed
    };
  }

  function findCaseInsensitiveFile(filesMap, targetPath) {
    var targetLower = normalizePath(targetPath).toLowerCase();
    var found = null;
    filesMap.forEach(function (fileObj) {
      if (!found && fileObj.lowerPath === targetLower) {
        found = fileObj;
      }
    });
    return found;
  }

  function decodeFileText(fileObj) {
    if (fileObj.textCache !== null) return fileObj.textCache;
    var text = typeof TextDecoder === "function"
      ? new TextDecoder("utf-8").decode(fileObj.bytes)
      : Buffer.from(fileObj.bytes).toString("utf8");
    fileObj.textCache = text;
    return text;
  }

  function encodeTextUtf8(str) {
    if (typeof TextEncoder === "function") {
      return new TextEncoder().encode(str);
    }
    return new Uint8Array(Buffer.from(str, "utf8"));
  }

  function extractBedrockIdentifier(jsonObj, relPath) {
    if (!jsonObj || typeof jsonObj !== "object") return null;
    var lower = relPath.toLowerCase();
    if (lower.indexOf("entities/") === 0 && jsonObj["minecraft:entity"] && jsonObj["minecraft:entity"].description) {
      return { kind: "entity", id: jsonObj["minecraft:entity"].description.identifier || null };
    }
    if (lower.indexOf("blocks/") === 0 && jsonObj["minecraft:block"] && jsonObj["minecraft:block"].description) {
      return { kind: "block", id: jsonObj["minecraft:block"].description.identifier || null };
    }
    if (lower.indexOf("items/") === 0 && jsonObj["minecraft:item"] && jsonObj["minecraft:item"].description) {
      return { kind: "item", id: jsonObj["minecraft:item"].description.identifier || null };
    }
    if (lower.indexOf("attachables/") === 0 && jsonObj["minecraft:attachable"] && jsonObj["minecraft:attachable"].description) {
      return { kind: "attachable", id: jsonObj["minecraft:attachable"].description.identifier || null };
    }
    if (lower.indexOf("spawn_rules/") === 0 && jsonObj["minecraft:spawn_rules"] && jsonObj["minecraft:spawn_rules"].description) {
      return { kind: "spawn_rule", id: jsonObj["minecraft:spawn_rules"].description.identifier || null };
    }
    if (lower.indexOf("recipes/") === 0) {
      var recipeKeys = ["minecraft:recipe_shaped", "minecraft:recipe_shapeless", "minecraft:recipe_furnace", "minecraft:recipe_brewing_mix", "minecraft:recipe_smithing_transform"];
      for (var i = 0; i < recipeKeys.length; i++) {
        var rNode = jsonObj[recipeKeys[i]];
        if (rNode && rNode.description && rNode.description.identifier) {
          return { kind: "recipe", id: rNode.description.identifier };
        }
      }
    }
    return null;
  }

  function isVanillaOverridePath(lowerPath) {
    return (
      lowerPath === "entities/player.json" ||
      lowerPath === "entity/player.entity.json" ||
      lowerPath === "attachables/player.json"
    );
  }

  function extractScriptImports(jsCode) {
    var specs = [];
    var re = /(?:import\s+(?:[\s\S]*?\s+from\s+)?|export\s+(?:[\s\S]*?\s+from\s+)|import\s*\()\s*["']([^"']+)["']/g;
    var match;
    while ((match = re.exec(jsCode)) !== null) {
      specs.push(match[1]);
    }
    return specs;
  }

  function detectLegacyScriptPatterns(jsCode) {
    var warnings = [];
    if (/\bworld\.events\b/.test(jsCode)) {
      warnings.push("Uses legacy 'world.events' (removed in newer @minecraft/server 1.x+/2.x; modern packs use world.afterEvents / world.beforeEvents).");
    }
    if (/\.runCommand\s*\(/.test(jsCode)) {
      warnings.push("Uses '.runCommand()' which is restricted in read-only beforeEvents or newer API versions.");
    }
    return warnings;
  }

  function parseLangLines(text) {
    var entries = new Map();
    var lines = String(text || "").split(/\r?\n/);
    for (var i = 0; i < lines.length; i++) {
      var raw = lines[i];
      var trimmed = raw.trim();
      if (!trimmed || trimmed.indexOf("##") === 0) continue;
      var eqIdx = raw.indexOf("=");
      if (eqIdx <= 0) continue;
      var key = raw.slice(0, eqIdx).trim();
      var valPart = raw.slice(eqIdx + 1);
      // Preserve value and optional trailing comment cleanly
      entries.set(key, valPart);
    }
    return entries;
  }

  function serializeLangMap(map) {
    var out = [];
    map.forEach(function (val, key) {
      out.push(key + "=" + val);
    });
    return out.join("\n") + (out.length ? "\n" : "");
  }

  function deepMergeObjects(baseObj, overlayObj) {
    if (!overlayObj || typeof overlayObj !== "object" || Array.isArray(overlayObj)) {
      return Array.isArray(overlayObj) ? overlayObj.slice() : overlayObj;
    }
    var result = Array.isArray(baseObj) ? {} : Object.assign({}, baseObj || {});
    var keys = Object.keys(overlayObj);
    for (var i = 0; i < keys.length; i++) {
      var key = keys[i];
      var nextVal = overlayObj[key];
      var prevVal = result[key];
      if (nextVal && typeof nextVal === "object" && !Array.isArray(nextVal)) {
        var baseSub = (prevVal && typeof prevVal === "object" && !Array.isArray(prevVal)) ? prevVal : {};
        result[key] = deepMergeObjects(baseSub, nextVal);
      } else {
        result[key] = Array.isArray(nextVal) ? nextVal.slice() : nextVal;
      }
    }
    return result;
  }

  function mergePlayerEntityJson(baseJson, overlayJson) {
    var merged = deepMergeObjects({}, baseJson);
    var entityKey = merged["minecraft:entity"] ? "minecraft:entity" : (overlayJson["minecraft:client_entity"] ? "minecraft:client_entity" : "minecraft:entity");
    if (!merged[entityKey]) merged[entityKey] = {};
    var ovEntity = overlayJson[entityKey];
    if (!ovEntity || typeof ovEntity !== "object") {
      return deepMergeObjects(baseJson, overlayJson);
    }

    var target = merged[entityKey];
    // Merge component_groups & events non-destructively
    if (ovEntity.component_groups) {
      target.component_groups = deepMergeObjects(target.component_groups || {}, ovEntity.component_groups);
    }
    if (ovEntity.events) {
      target.events = deepMergeObjects(target.events || {}, ovEntity.events);
    }
    if (ovEntity.components) {
      target.components = deepMergeObjects(target.components || {}, ovEntity.components);
    }
    if (ovEntity.description) {
      if (!target.description) target.description = {};
      if (ovEntity.description.animations) {
        target.description.animations = Object.assign({}, target.description.animations || {}, ovEntity.description.animations);
      }
      if (ovEntity.description.scripts && ovEntity.description.scripts.animate) {
        if (!target.description.scripts) target.description.scripts = {};
        var existingAnim = Array.isArray(target.description.scripts.animate)
          ? target.description.scripts.animate.slice()
          : [];
        var extraAnim = ovEntity.description.scripts.animate;
        var seenAnim = new Set(existingAnim.map(function (a) { return JSON.stringify(a); }));
        for (var i = 0; i < extraAnim.length; i++) {
          var sig = JSON.stringify(extraAnim[i]);
          if (!seenAnim.has(sig)) {
            existingAnim.push(extraAnim[i]);
            seenAnim.add(sig);
          }
        }
        target.description.scripts.animate = existingAnim;
      }
      if (ovEntity.description.properties) {
        target.description.properties = Object.assign({}, target.description.properties || {}, ovEntity.description.properties);
      }
    }
    return merged;
  }

  /**
   * Resolves a relative JS import specifier inside scripts/<slug>/ cleanly when files move into scripts/<slug>/...
   * Relative imports stay intact if the whole subtree moved into scripts/<slug>/, EXCEPT entries imported by the root barrel!
   */
  function rewriteScriptImportForBarrel(subpackSlug, entryPath) {
    var clean = normalizePath(entryPath).replace(/^scripts\//i, "");
    return "./" + subpackSlug + "/" + clean;
  }

  /**
   * Builds a complete Pre-Flight Read-Only Analysis across unpacked subpacks without modifying anything.
   */
  async function analyzePacks(packDescriptors, loadBufferFn, onProgress) {
    var allSubpacks = [];
    var packSummaries = [];
    var globalWarnings = [];
    var totalCompressed = 0;
    var totalUncompressed = 0;
    var highestEngineVersion = [1, 20, 0];

    for (var i = 0; i < packDescriptors.length; i++) {
      var desc = packDescriptors[i];
      totalCompressed += desc.sizeBytes || 0;
      if (onProgress) {
        onProgress(Math.round((i / packDescriptors.length) * 60), "Scanning " + desc.name + "...");
      }
      var buffer = await loadBufferFn(desc, i);
      var extracted = await extractSubpacksFromBuffer(buffer, desc, i);
      buffer = null; // allow immediate GC of raw ZIP buffer

      totalUncompressed += extracted.uncompressedBytes;
      for (var w = 0; w < extracted.warnings.length; w++) {
        globalWarnings.push(extracted.warnings[w]);
      }

      var hasBp = extracted.subpacks.some(function (s) { return s.type === "BP"; });
      var hasRp = extracted.subpacks.some(function (s) { return s.type === "RP"; });
      var detectedKind = hasBp && hasRp ? "Add-on (BP + RP)" : (hasBp ? "Behavior Pack" : (hasRp ? "Resource Pack" : "Archive"));
      var firstIcon = null;
      var minEng = [1, 20, 0];
      var scriptMods = [];

      for (var s = 0; s < extracted.subpacks.length; s++) {
        var sp = extracted.subpacks[s];
        allSubpacks.push(sp);
        if (!firstIcon && sp.iconDataUri) firstIcon = sp.iconDataUri;
        if (compareVersions(sp.minEngineVersion, minEng) > 0) minEng = sp.minEngineVersion;
        if (compareVersions(sp.minEngineVersion, highestEngineVersion) > 0) highestEngineVersion = sp.minEngineVersion;
        for (var sd = 0; sd < sp.scriptDeps.length; sd++) {
          scriptMods.push(sp.scriptDeps[sd].moduleName + "@" + sp.scriptDeps[sd].version);
        }
      }

      if (extracted.subpacks.length === 0) {
        globalWarnings.push("'" + desc.name + "' has no valid Bedrock manifest.json inside it.");
      }

      packSummaries.push({
        packIndex: i,
        name: desc.name,
        detectedType: detectedKind,
        subpackCount: extracted.subpacks.length,
        iconDataUri: firstIcon,
        minEngineVersion: minEng,
        scriptDependencies: Array.from(new Set(scriptMods)),
        uncompressedBytes: extracted.uncompressedBytes
      });
    }

    if (onProgress) onProgress(75, "Cross-referencing assets, IDs, and scripts...");

    // Build path collision & identifier tables across BP and RP separately
    var pathBuckets = new Map(); // key = scope + "::" + lowerPath
    var idBuckets = new Map();   // key = scope + "::" + kind + "::" + id
    var atlasShortnameBuckets = new Map(); // key = item_texture/terrain_texture + "::" + shortname
    var jsoncFixFiles = [];
    var brokenJsonFiles = [];
    var caseMismatches = [];
    var missingReferences = [];
    var sharedRegistriesTouched = new Set();
    var playerJsonOwners = [];
    var autoDedupCount = 0;

    // Build archive lowercase file lookups per scope for broken-link & case checking
    var scopeFileMaps = { BP: new Map(), RP: new Map() };
    for (var spIdx = 0; spIdx < allSubpacks.length; spIdx++) {
      var sub = allSubpacks[spIdx];
      var scMap = scopeFileMaps[sub.type] || scopeFileMaps.RP;
      sub.files.forEach(function (fileObj) {
        scMap.set(fileObj.lowerPath, fileObj.relPath);
      });
    }

    for (var k = 0; k < allSubpacks.length; k++) {
      var spk = allSubpacks[k];
      spk.files.forEach(function (fileObj) {
        var lp = fileObj.lowerPath;
        if (lp === "manifest.json" || lp === "pack_icon.png") return;
        if (lp.indexOf("scripts/") === 0) return; // handled in script isolation section

        if (SHARED_REGISTRY_FILES.has(lp) || (lp.indexOf("texts/") === 0 && lp.endsWith(".lang"))) {
          sharedRegistriesTouched.add(spk.type + ":" + fileObj.relPath);
          if (lp.endsWith(".json")) {
            var regParse = tryParseJsonc(decodeFileText(fileObj));
            if (!regParse.ok) {
              brokenJsonFiles.push(spk.packName + " → " + fileObj.relPath + " (" + regParse.error + ")");
            } else {
              if (regParse.wasSanitized) {
                jsoncFixFiles.push(spk.packName + " → " + fileObj.relPath);
              }
              if (lp === "textures/item_texture.json" || lp === "textures/terrain_texture.json") {
                var texData = regParse.value && regParse.value.texture_data;
                if (texData && typeof texData === "object") {
                  Object.keys(texData).forEach(function (shortName) {
                    var bucketKey = lp + "::" + shortName;
                    if (!atlasShortnameBuckets.has(bucketKey)) atlasShortnameBuckets.set(bucketKey, []);
                    atlasShortnameBuckets.get(bucketKey).push({
                      packIndex: spk.packIndex,
                      packName: spk.packName,
                      valueJson: JSON.stringify(texData[shortName])
                    });
                    // Verify texture paths exist & check case-sensitivity / redundant extension
                    var entryObj = texData[shortName];
                    var rawTexList = [];
                    if (entryObj && typeof entryObj.textures === "string") rawTexList.push(entryObj.textures);
                    else if (entryObj && Array.isArray(entryObj.textures)) {
                      for (var ti = 0; ti < entryObj.textures.length; ti++) {
                        var tItem = entryObj.textures[ti];
                        if (typeof tItem === "string") rawTexList.push(tItem);
                        else if (tItem && typeof tItem.path === "string") rawTexList.push(tItem.path);
                      }
                    }
                    for (var rti = 0; rti < rawTexList.length; rti++) {
                      var rawTex = normalizePath(rawTexList[rti]);
                      if (!rawTex) continue;
                      var noExt = rawTex.replace(/\.(png|tga|jpg|jpeg)$/i, "");
                      if (rawTex !== noExt) {
                        caseMismatches.push({
                          packName: spk.packName,
                          file: fileObj.relPath,
                          detail: "Trimmed extension on '" + rawTex + "'"
                        });
                      }
                      var candidates = [noExt + ".png", noExt + ".tga", noExt + ".jpg", rawTex];
                      var foundExact = false;
                      var foundCase = false;
                      for (var ci = 0; ci < candidates.length; ci++) {
                        var cand = candidates[ci];
                        if (scopeFileMaps.RP.has(cand.toLowerCase())) {
                          foundCase = true;
                          var actual = scopeFileMaps.RP.get(cand.toLowerCase());
                          if (actual === cand) foundExact = true;
                          else {
                            caseMismatches.push({
                              packName: spk.packName,
                              file: fileObj.relPath,
                              detail: "'" + cand + "' → '" + actual + "'"
                            });
                          }
                          break;
                        }
                      }
                      if (!foundCase && rawTex.indexOf("textures/") === 0 && !spk.files.has(rawTex)) {
                        // Ignore vanilla texture references cleanly unless obviously custom namespace/folder
                        if (rawTex.indexOf("/custom") >= 0 || spk.files.size > 0) {
                          // Only flag missing custom path if no vanilla texture folder match
                          var isLikelyVanilla = /^textures\/(blocks|items|entity|ui|environment|particle)\//.test(noExt.toLowerCase());
                          if (!isLikelyVanilla) {
                            missingReferences.push(spk.packName + " (" + fileObj.relPath + "): missing texture '" + rawTex + "'");
                          }
                        }
                      }
                    }
                  });
                }
              }
            }
          }
          return;
        }

        if (isVanillaOverridePath(lp)) {
          playerJsonOwners.push({
            packIndex: spk.packIndex,
            packName: spk.packName,
            relPath: fileObj.relPath,
            scope: spk.type
          });
        }

        // JSON check & identifier extraction
        if (lp.endsWith(".json")) {
          var parsedFile = tryParseJsonc(decodeFileText(fileObj));
          if (!parsedFile.ok) {
            brokenJsonFiles.push(spk.packName + " → " + fileObj.relPath + " (" + parsedFile.error + ")");
          } else {
            if (parsedFile.wasSanitized) {
              jsoncFixFiles.push(spk.packName + " → " + fileObj.relPath);
            }
            var extractedId = isVanillaOverridePath(lp) ? null : extractBedrockIdentifier(parsedFile.value, fileObj.relPath);
            if (extractedId && extractedId.id) {
              var idKey = spk.type + "::" + extractedId.kind + "::" + extractedId.id.toLowerCase();
              if (!idBuckets.has(idKey)) idBuckets.set(idKey, []);
              idBuckets.get(idKey).push({
                packIndex: spk.packIndex,
                packName: spk.packName,
                nsPrefix: spk.nsPrefix,
                scope: spk.type,
                kind: extractedId.kind,
                identifier: extractedId.id,
                relPath: fileObj.relPath,
                crc32: fileObj.crc32
              });
            }
          }
        }

        var bucketKey = spk.type + "::" + lp;
        if (!pathBuckets.has(bucketKey)) {
          pathBuckets.set(bucketKey, []);
        }
        pathBuckets.get(bucketKey).push({
          subpack: spk,
          fileObj: fileObj
        });
      });
    }

    // Classify file conflicts vs byte-identical auto-dedup
    var fileConflicts = [];
    pathBuckets.forEach(function (entries, bucketKey) {
      if (entries.length <= 1) return;
      // Collapse entries belonging to same source pack index first if nested
      var byPack = new Map();
      for (var i = 0; i < entries.length; i++) {
        if (!byPack.has(entries[i].subpack.packIndex)) {
          byPack.set(entries[i].subpack.packIndex, entries[i]);
        }
      }
      var uniqueEntries = Array.from(byPack.values());
      if (uniqueEntries.length <= 1) return;

      var firstSig = uniqueEntries[0].fileObj.size + ":" + uniqueEntries[0].fileObj.crc32;
      var allIdentical = uniqueEntries.every(function (e) {
        return (e.fileObj.size + ":" + e.fileObj.crc32) === firstSig;
      });

      if (allIdentical) {
        autoDedupCount += (uniqueEntries.length - 1);
        return;
      }

      var sample = uniqueEntries[0];
      var lower = sample.fileObj.lowerPath;
      var category = "definition";
      if (isPreviewableImage(lower) || lower.endsWith(".tga")) category = "texture";
      else if (isVanillaOverridePath(lower)) category = "vanilla_override";
      else if (lower.indexOf("models/") === 0) category = "model";
      else if (lower.indexOf("sounds/") === 0) category = "sound";

      var candidates = uniqueEntries.map(function (e) {
        var previewUri = null;
        if (isPreviewableImage(e.fileObj.lowerPath) && e.fileObj.bytes.length <= 384 * 1024) {
          previewUri = "data:" + mimeFromImagePath(e.fileObj.relPath) + ";base64," + uint8ToBase64(e.fileObj.bytes);
        }
        return {
          packIndex: e.subpack.packIndex,
          packName: e.subpack.packName,
          sizeBytes: e.fileObj.size,
          previewDataUri: previewUri
        };
      });

      fileConflicts.push({
        conflictId: bucketKey,
        scope: sample.subpack.type,
        relativePath: sample.fileObj.relPath,
        category: category,
        candidates: candidates
      });
    });

    // Identifier conflicts (exclude identical definitions across packs)
    var idConflicts = [];
    idBuckets.forEach(function (owners, idKey) {
      var byPack = new Map();
      for (var i = 0; i < owners.length; i++) {
        if (!byPack.has(owners[i].packIndex)) byPack.set(owners[i].packIndex, owners[i]);
      }
      var unique = Array.from(byPack.values());
      if (unique.length <= 1) return;
      var sig0 = unique[0].crc32;
      if (unique.every(function (o) { return o.crc32 === sig0; })) return;
      idConflicts.push({
        conflictId: idKey,
        scope: unique[0].scope,
        kind: unique[0].kind,
        identifier: unique[0].identifier,
        candidates: unique.map(function (u) {
          return {
            packIndex: u.packIndex,
            packName: u.packName,
            relPath: u.relPath
          };
        })
      });
    });

    // Atlas shortname collisions
    var atlasCollisions = 0;
    atlasShortnameBuckets.forEach(function (list) {
      var packs = new Set(list.map(function (x) { return x.packIndex; }));
      if (packs.size <= 1) return;
      var val0 = list[0].valueJson;
      if (!list.every(function (x) { return x.valueJson === val0; })) {
        atlasCollisions++;
      }
    });

    // Script API compatibility & import scan
    var scriptPacks = [];
    var scriptWarnings = [];
    var serverMajorVersions = new Map(); // moduleName -> Set<major>
    var serverAllVersions = new Map();   // moduleName -> Set<raw>

    for (var si = 0; si < allSubpacks.length; si++) {
      var spScript = allSubpacks[si];
      if (spScript.type !== "BP") continue;
      var jsFiles = [];
      spScript.files.forEach(function (f) {
        if (f.lowerPath.indexOf("scripts/") === 0 && (f.lowerPath.endsWith(".js") || f.lowerPath.endsWith(".mjs"))) {
          jsFiles.push(f);
        }
      });
      if (jsFiles.length === 0 && !spScript.scriptEntry) continue;

      var legacyHits = [];
      for (var ji = 0; ji < jsFiles.length; ji++) {
        var code = decodeFileText(jsFiles[ji]);
        var legacy = detectLegacyScriptPatterns(code);
        for (var li = 0; li < legacy.length; li++) {
          legacyHits.push(jsFiles[ji].relPath + ": " + legacy[li]);
        }
        var imports = extractScriptImports(code);
        for (var ii = 0; ii < imports.length; ii++) {
          var imp = imports[ii];
          if (imp.indexOf("@minecraft/") === 0) {
            // Confirm dependency exists in manifest
            var declared = spScript.scriptDeps.some(function (d) { return d.moduleName === imp; });
            if (!declared) {
              scriptWarnings.push(spScript.packName + " imports '" + imp + "' in " + jsFiles[ji].relPath + " without declaring it in manifest dependencies.");
            }
          }
        }
      }

      for (var dIdx = 0; dIdx < spScript.scriptDeps.length; dIdx++) {
        var depObj = spScript.scriptDeps[dIdx];
        if (!serverMajorVersions.has(depObj.moduleName)) serverMajorVersions.set(depObj.moduleName, new Set());
        if (!serverAllVersions.has(depObj.moduleName)) serverAllVersions.set(depObj.moduleName, new Set());
        var parsedSem = parseSemverString(depObj.version);
        if (parsedSem) {
          serverMajorVersions.get(depObj.moduleName).add(parsedSem.major + (parsedSem.prerelease ? "-beta" : ""));
        } else {
          serverMajorVersions.get(depObj.moduleName).add(depObj.version);
        }
        serverAllVersions.get(depObj.moduleName).add(depObj.version);
      }

      scriptPacks.push({
        packIndex: spScript.packIndex,
        packName: spScript.packName,
        entryFile: spScript.scriptEntry || (jsFiles[0] ? jsFiles[0].relPath : null),
        jsFileCount: jsFiles.length,
        dependencies: spScript.scriptDeps,
        legacyWarnings: legacyHits
      });
    }

    var hasMajorScriptMismatch = false;
    var hasMinorScriptDifference = false;
    serverMajorVersions.forEach(function (majSet, modName) {
      if (majSet.size > 1) {
        hasMajorScriptMismatch = true;
        scriptWarnings.push("Incompatible '" + modName + "' versions across packs: " + Array.from(serverAllVersions.get(modName)).join(" vs "));
      } else if (serverAllVersions.get(modName).size > 1) {
        hasMinorScriptDifference = true;
        scriptWarnings.push("Minor version difference on '" + modName + "' (" + Array.from(serverAllVersions.get(modName)).join(", ") + ") — can align to highest compatible version.");
      }
    });

    for (var spw = 0; spw < scriptPacks.length; spw++) {
      for (var lw = 0; lw < scriptPacks[spw].legacyWarnings.length; lw++) {
        scriptWarnings.push(scriptPacks[spw].packName + " — " + scriptPacks[spw].legacyWarnings[lw]);
      }
    }

    // Build categorized Planned Compatibility Changes (Make Compatible)
    var plannedFixes = [];
    plannedFixes.push({
      id: "MANIFEST_UUID_LINK",
      category: "Manifest & Links",
      title: "Regenerate UUID v4 & Link BP ↔ RP",
      description: "Generates fresh unique UUIDs for merged manifests and wires Behavior ↔ Resource dependencies cleanly.",
      affectedCount: Math.max(1, allSubpacks.length),
      enabledByDefault: true
    });
    plannedFixes.push({
      id: "ENGINE_VERSION_ALIGN",
      category: "Manifest & Links",
      title: "Align min_engine_version (" + formatVersionTuple(highestEngineVersion) + ")",
      description: "Sets a unified Bedrock engine target across merged manifests and normalizes legacy version strings.",
      affectedCount: allSubpacks.length,
      enabledByDefault: true
    });
    if (autoDedupCount > 0) {
      plannedFixes.push({
        id: "AUTO_DEDUP_IDENTICAL",
        category: "Assets & Cleanup",
        title: "Collapse " + autoDedupCount + " Byte-Identical Duplicates",
        description: "Automatically deduplicates identical files across packs so they don't clutter Conflict Center.",
        affectedCount: autoDedupCount,
        enabledByDefault: true
      });
    }
    if (sharedRegistriesTouched.size > 0) {
      plannedFixes.push({
        id: "DEEP_MERGE_REGISTRIES",
        category: "Registries & JSON",
        title: "Deep-Merge " + sharedRegistriesTouched.size + " Shared Registries",
        description: "Merges blocks.json, item_texture.json, terrain_texture.json, sounds, UI defs, and .lang keys without overwriting.",
        affectedCount: sharedRegistriesTouched.size,
        enabledByDefault: true
      });
    }
    if (playerJsonOwners.length > 1) {
      plannedFixes.push({
        id: "PLAYER_VANILLA_MERGE",
        category: "Vanilla & Entities",
        title: "Deep-Merge player.json & Vanilla Entities",
        description: "Combines animations, scripts.animate, component_groups, and events across " + playerJsonOwners.length + " overlapping packs.",
        affectedCount: playerJsonOwners.length,
        enabledByDefault: true
      });
    }
    if (idConflicts.length > 0 || atlasCollisions > 0) {
      plannedFixes.push({
        id: "ID_PREFIX_PROPAGATE",
        category: "IDs & References",
        title: "Auto-Prefix & Propagate Clashing IDs",
        description: "Rewrites conflicting identifiers or atlas keys and updates recipes, loot tables, .lang, entities, and attachables.",
        affectedCount: idConflicts.length + atlasCollisions,
        enabledByDefault: true
      });
    }
    if (caseMismatches.length > 0 || fileConflicts.length > 0) {
      plannedFixes.push({
        id: "ASSET_CASE_RELINK",
        category: "Textures & Links",
        title: "Case-Sensitivity & Renamed Asset Relinking",
        description: "Repairs texture case mismatches, removes invalid suffixes, and relinks renamed textures/models/sounds.",
        affectedCount: Math.max(caseMismatches.length, 1),
        enabledByDefault: true
      });
    }
    if (scriptPacks.length > 0) {
      plannedFixes.push({
        id: "SCRIPT_ISOLATE_BARREL",
        category: "Scripts & API",
        title: "Isolate Scripts + Synthesize Unified Barrel",
        description: "Moves scripts to scripts/<pack_id>/, generates scripts/mcforge_entry.js, and harmonizes script_eval dependencies.",
        affectedCount: scriptPacks.length,
        enabledByDefault: true
      });
    }
    if (jsoncFixFiles.length > 0) {
      plannedFixes.push({
        id: "JSONC_SCHEMA_SANITIZE",
        category: "JSONC & Schemas",
        title: "Sanitize " + jsoncFixFiles.length + " JSONC / Commented Files",
        description: "Strips BOM, comments, and trailing commas safely before merging JSON structures.",
        affectedCount: jsoncFixFiles.length,
        enabledByDefault: true
      });
    }

    var allWarnings = globalWarnings
      .concat(brokenJsonFiles.map(function (x) { return "Broken JSON: " + x; }))
      .concat(missingReferences)
      .concat(scriptWarnings);

    if (totalUncompressed > 80 * 1024 * 1024) {
      allWarnings.unshift("Combined unpacked size is ~" + Math.round(totalUncompressed / (1024 * 1024)) + " MB (>80 MB WebView memory advisory). Streaming mode is active.");
    }

    if (onProgress) onProgress(100, "Pre-flight scan complete.");

    // Release binary payloads immediately after read-only analysis
    for (var relIdx = 0; relIdx < allSubpacks.length; relIdx++) {
      allSubpacks[relIdx].files.clear();
    }

    return {
      packs: packSummaries,
      totalCompressedBytes: totalCompressed,
      totalUncompressedBytes: totalUncompressed,
      highestEngineVersion: highestEngineVersion,
      autoDedupedCount: autoDedupCount,
      fileConflicts: fileConflicts,
      idConflicts: idConflicts,
      scriptAnalysis: {
        scriptPackCount: scriptPacks.length,
        packs: scriptPacks,
        hasMajorMismatch: hasMajorScriptMismatch,
        hasMinorDifference: hasMinorScriptDifference,
        warnings: scriptWarnings
      },
      plannedFixes: plannedFixes,
      warnings: allWarnings,
      compatibleCount: packSummaries.filter(function (p) { return p.subpackCount > 0; }).length,
      autoFixableCount: plannedFixes.length,
      needsChoiceCount: fileConflicts.length + idConflicts.length + (hasMajorScriptMismatch ? 1 : 0)
    };
  }

  /**
   * Executes the Industrial Deep Merge using the confirmed rules & streams output chunks directly.
   */
  async function executeMerge(packDescriptors, loadBufferFn, config, onProgress, onChunkBase64) {
    if (!JSZipRef) throw new Error("JSZip library is not loaded.");
    var orderedIndices = Array.isArray(config.packOrder) && config.packOrder.length === packDescriptors.length
      ? config.packOrder.slice()
      : packDescriptors.map(function (_, idx) { return idx; });

    var enabledFixes = new Set(Array.isArray(config.enabledFixIds) ? config.enabledFixIds : []);
    var fileResolutions = config.fileResolutions || {};
    var idResolutions = config.idResolutions || {};
    var scriptResolution = config.scriptResolution || "ISOLATE_BARREL";
    var targetEngineVersion = normalizeVersionTuple(config.targetEngineVersion || [1, 20, 80]);

    var priorityRankByPackIndex = new Map();
    for (var rank = 0; rank < orderedIndices.length; rank++) {
      priorityRankByPackIndex.set(orderedIndices[rank], rank);
    }

    if (onProgress) onProgress(5, "Unpacking prioritized add-on archives...");

    var allSubpacks = [];
    for (var p = 0; p < orderedIndices.length; p++) {
      var origIdx = orderedIndices[p];
      var desc = packDescriptors[origIdx];
      var pct = 5 + Math.round((p / orderedIndices.length) * 30);
      if (onProgress) onProgress(pct, "Loading " + desc.name + "...");
      var buf = await loadBufferFn(desc, origIdx);
      var extracted = await extractSubpacksFromBuffer(buf, desc, origIdx);
      buf = null;
      if (extracted.warnings.length > 0) {
        desc._extractedWarnings = extracted.warnings;
      }
      for (var s = 0; s < extracted.subpacks.length; s++) {
        allSubpacks.push(extracted.subpacks[s]);
      }
    }

    var bpSubpacks = allSubpacks.filter(function (s) { return s.type === "BP"; });
    var rpSubpacks = allSubpacks.filter(function (s) { return s.type === "RP"; });

    var outZip = new JSZipRef();
    var writtenPaths = new Set();

    function safeAddToZip(fullZipPath, content) {
      var clean = normalizePath(fullZipPath);
      var key = clean.toLowerCase();
      if (writtenPaths.has(key)) return false;
      writtenPaths.add(key);
      outZip.file(clean, content);
      return true;
    }

    var report = {
      packsMerged: orderedIndices.length,
      mergedJsonCount: 0,
      deepMergedRegistries: [],
      textureWinnersChosen: 0,
      idWinnersChosen: 0,
      renamedConflictsCount: 0,
      skippedConflictsCount: 0,
      autoDedupedCount: 0,
      appliedAutoFixes: Array.from(enabledFixes),
      warnings: [],
      scriptBarrelGenerated: false,
      hasBehaviorPack: bpSubpacks.length > 0,
      hasResourcePack: rpSubpacks.length > 0
    };

    for (var wp = 0; wp < orderedIndices.length; wp++) {
      var wDesc = packDescriptors[orderedIndices[wp]];
      if (Array.isArray(wDesc._extractedWarnings)) {
        for (var wpi = 0; wpi < wDesc._extractedWarnings.length; wpi++) {
          report.warnings.push(wDesc._extractedWarnings[wpi]);
        }
        delete wDesc._extractedWarnings;
      }
    }
    for (var us = 0; us < allSubpacks.length; us++) {
      if (allSubpacks[us].type === "UNKNOWN") {
        report.warnings.push("Skipped unsupported or empty manifest in '" + allSubpacks[us].packName + "'.");
      }
    }

    var globalAssetRenames = []; // { scope, fromLower, fromNoExtLower, toRelPath, toNoExt }
    var globalIdRenames = [];    // { fromId, toId }

    function mergeScope(subpacks, scopeName, rootFolderName) {
      if (subpacks.length === 0) return null;

      var blocksJson = null;
      var itemTextureJson = null;
      var terrainTextureJson = null;
      var itemTextureSlices = [];    // { packIndex, value }
      var terrainTextureSlices = []; // { packIndex, value }
      var flipbookJson = null;
      var soundsJson = null;
      var soundDefsJson = null;
      var biomesClientJson = null;
      var uiDefsJson = null;
      var globalVarsJson = null;
      var languagesSet = new Set();
      var langMaps = new Map(); // lowerPath -> { relPath, map: Map<key, val> }
      var langEntriesByPack = new Map(); // packIndex -> Map<key, val>
      var playerJsonAccum = new Map(); // lowerPath -> merged object
      var packIconBytes = null;
      var mergedCapabilities = new Set();
      var combinedScriptDeps = new Map(); // module_name -> best version
      var barrelImports = [];
      var nonRegistryPathGroups = new Map(); // lowerPath -> [{ subpack, fileObj }]
      var deferredJsonFiles = []; // { zipPath, parsedValue, needsWrite }
      var blocksSlices = [];
      var soundsSlices = [];
      var soundDefsSlices = [];
      var biomesClientSlices = [];
      var globalVarsSlices = [];

      // Build case-sensitivity lookup map for RP/BP
      var actualCaseLookup = new Map();
      for (var sc = 0; sc < subpacks.length; sc++) {
        subpacks[sc].files.forEach(function (fo) {
          if (!actualCaseLookup.has(fo.lowerPath)) {
            actualCaseLookup.set(fo.lowerPath, fo.relPath);
          }
        });
      }

      for (var i = 0; i < subpacks.length; i++) {
        var sp = subpacks[i];
        if (!packIconBytes) {
          var ico = sp.files.get("pack_icon.png") || findCaseInsensitiveFile(sp.files, "pack_icon.png");
          if (ico) packIconBytes = ico.bytes;
        }
        for (var c = 0; c < sp.capabilities.length; c++) {
          mergedCapabilities.add(sp.capabilities[c]);
        }

        // Script handling per pack (BP only)
        if (scopeName === "BP" && scriptResolution !== "SKIP_SCRIPTS") {
          var keepThisPackScripts = true;
          if (scriptResolution.indexOf("KEEP_PACK:") === 0) {
            var keepIdx = parseInt(scriptResolution.slice("KEEP_PACK:".length), 10);
            keepThisPackScripts = (sp.packIndex === keepIdx);
          }

          if (keepThisPackScripts) {
            var packJsFiles = [];
            sp.files.forEach(function (f) {
              if (f.lowerPath.indexOf("scripts/") === 0) packJsFiles.push(f);
            });
            if (packJsFiles.length > 0) {
              mergedCapabilities.add("script_eval");
              for (var sd = 0; sd < sp.scriptDeps.length; sd++) {
                var dep = sp.scriptDeps[sd];
                var prevVer = combinedScriptDeps.get(dep.moduleName);
                if (!prevVer) {
                  combinedScriptDeps.set(dep.moduleName, dep.version);
                } else {
                  var pNew = parseSemverString(dep.version);
                  var pOld = parseSemverString(prevVer);
                  if (pNew && pOld && compareVersions([pNew.major, pNew.minor, pNew.patch], [pOld.major, pOld.minor, pOld.patch]) > 0) {
                    combinedScriptDeps.set(dep.moduleName, dep.version);
                  }
                }
              }

              var useIsolate = enabledFixes.has("SCRIPT_ISOLATE_BARREL") || scriptResolution === "ISOLATE_BARREL";
              for (var jf = 0; jf < packJsFiles.length; jf++) {
                var scriptFile = packJsFiles[jf];
                var relInsideScripts = scriptFile.relPath.replace(/^scripts\//i, "");
                var destScriptPath = useIsolate
                  ? (rootFolderName + "/scripts/" + sp.slug + "/" + relInsideScripts)
                  : (rootFolderName + "/scripts/" + relInsideScripts);
                safeAddToZip(destScriptPath, scriptFile.bytes);
              }

              var chosenEntry = sp.scriptEntry || (packJsFiles.find(function (f) {
                return f.lowerPath.endsWith(".js") || f.lowerPath.endsWith(".mjs");
              }) || {}).relPath;
              if (chosenEntry) {
                if (useIsolate) {
                  barrelImports.push(rewriteScriptImportForBarrel(sp.slug, chosenEntry));
                } else {
                  barrelImports.push("./" + normalizePath(chosenEntry).replace(/^scripts\//i, ""));
                }
              }
            }
          }
        }

        // Partition non-script files into Shared Registries vs Player/Vanilla vs Regular Files
        sp.files.forEach(function (fileObj) {
          var lp = fileObj.lowerPath;
          if (lp === "manifest.json" || lp === "pack_icon.png" || lp.indexOf("scripts/") === 0) return;

          var useDeepReg = enabledFixes.has("DEEP_MERGE_REGISTRIES");
          if (useDeepReg && lp === "texts/languages.json") {
            var langListParsed = tryParseJsonc(decodeFileText(fileObj));
            if (langListParsed.ok && Array.isArray(langListParsed.value)) {
              langListParsed.value.forEach(function (lc) { languagesSet.add(String(lc)); });
              report.mergedJsonCount++;
              report.deepMergedRegistries.push(fileObj.relPath);
            }
            return;
          }

          if (useDeepReg && lp.indexOf("texts/") === 0 && lp.endsWith(".lang")) {
            if (!langMaps.has(lp)) {
              langMaps.set(lp, { relPath: fileObj.relPath, map: new Map() });
            }
            var langBucket = langMaps.get(lp);
            var parsedLang = parseLangLines(decodeFileText(fileObj));
            if (!langEntriesByPack.has(sp.packIndex)) {
              langEntriesByPack.set(sp.packIndex, new Map());
            }
            var packLangStore = langEntriesByPack.get(sp.packIndex);
            parsedLang.forEach(function (v, k) {
              packLangStore.set(k, v);
              // Highest priority pack (earliest in ordered subpacks) wins conflicting keys
              if (!langBucket.map.has(k)) {
                langBucket.map.set(k, v);
              }
            });
            report.deepMergedRegistries.push(langBucket.relPath);
            return;
          }

          if (useDeepReg && SHARED_REGISTRY_FILES.has(lp)) {
            var parsedReg = tryParseJsonc(decodeFileText(fileObj));
            if (!parsedReg.ok || !parsedReg.value || typeof parsedReg.value !== "object") {
              report.warnings.push("Skipped corrupt registry JSON: " + sp.packName + " → " + fileObj.relPath);
              return;
            }
            report.mergedJsonCount++;
            report.deepMergedRegistries.push(fileObj.relPath);
            if (lp === "blocks.json") {
              blocksSlices.push(parsedReg.value);
            } else if (lp === "textures/item_texture.json") {
              itemTextureSlices.push({ packIndex: sp.packIndex, value: parsedReg.value });
            } else if (lp === "textures/terrain_texture.json") {
              terrainTextureSlices.push({ packIndex: sp.packIndex, value: parsedReg.value });
            } else if (lp === "textures/flipbook_textures.json") {
              var prevArr = Array.isArray(flipbookJson) ? flipbookJson : [];
              var nextArr = Array.isArray(parsedReg.value) ? parsedReg.value : [];
              var seenTiles = new Set(prevArr.map(function (x) { return (x && x.atlas_tile) || JSON.stringify(x); }));
              for (var fi = 0; fi < nextArr.length; fi++) {
                var tileKey = (nextArr[fi] && nextArr[fi].atlas_tile) || JSON.stringify(nextArr[fi]);
                if (!seenTiles.has(tileKey)) {
                  prevArr.push(nextArr[fi]);
                  seenTiles.add(tileKey);
                }
              }
              flipbookJson = prevArr;
            } else if (lp === "sounds.json") {
              soundsSlices.push(parsedReg.value);
            } else if (lp === "sounds/sound_definitions.json") {
              soundDefsSlices.push(parsedReg.value);
            } else if (lp === "biomes_client.json") {
              biomesClientSlices.push(parsedReg.value);
            } else if (lp === "ui/_ui_defs.json") {
              var prevDefs = (uiDefsJson && Array.isArray(uiDefsJson.ui_defs)) ? uiDefsJson.ui_defs : [];
              var nextDefs = Array.isArray(parsedReg.value.ui_defs) ? parsedReg.value.ui_defs : [];
              uiDefsJson = { ui_defs: Array.from(new Set(prevDefs.concat(nextDefs))) };
            } else if (lp === "ui/_global_variables.json") {
              globalVarsSlices.push(parsedReg.value);
            }
            return;
          }

          if (!nonRegistryPathGroups.has(lp)) nonRegistryPathGroups.set(lp, []);
          nonRegistryPathGroups.get(lp).push({ subpack: sp, fileObj: fileObj });
        });
      }

      // Merge collected registry slices from lowest priority -> highest priority so Priority #1 wins conflicts
      for (var bs = blocksSlices.length - 1; bs >= 0; bs--) {
        blocksJson = deepMergeObjects(blocksJson || {}, blocksSlices[bs]);
      }
      for (var ss = soundsSlices.length - 1; ss >= 0; ss--) {
        soundsJson = deepMergeObjects(soundsJson || {}, soundsSlices[ss]);
      }
      for (var sds = soundDefsSlices.length - 1; sds >= 0; sds--) {
        soundDefsJson = deepMergeObjects(soundDefsJson || { format_version: "1.14.0", sound_definitions: {} }, soundDefsSlices[sds]);
      }
      for (var bcs = biomesClientSlices.length - 1; bcs >= 0; bcs--) {
        biomesClientJson = deepMergeObjects(biomesClientJson || {}, biomesClientSlices[bcs]);
      }
      for (var gvs = globalVarsSlices.length - 1; gvs >= 0; gvs--) {
        globalVarsJson = deepMergeObjects(globalVarsJson || {}, globalVarsSlices[gvs]);
      }

      function processSingleEntry(single, lp) {
        if (lp.endsWith(".json")) {
          var pSingle = tryParseJsonc(decodeFileText(single.fileObj));
          if (pSingle.ok) {
            var exSingle = extractBedrockIdentifier(pSingle.value, single.fileObj.relPath);
            if (exSingle && exSingle.id) {
              var idConflictKey = scopeName + "::" + exSingle.kind + "::" + exSingle.id.toLowerCase();
              var idChoice = idResolutions[idConflictKey];
              if (idChoice === "AUTO_PREFIX") {
                var renamedId = applyIdPrefix(exSingle.id, single.subpack.nsPrefix);
                if (renamedId !== exSingle.id) {
                  rewriteIdentifierInParsedJson(pSingle.value, exSingle, renamedId);
                  globalIdRenames.push({ packIndex: single.subpack.packIndex, fromId: exSingle.id, toId: renamedId });
                }
              }
            }
            report.mergedJsonCount++;
            if (isCrossPropagatableJsonPath(lp) || pSingle.wasSanitized) {
              deferredJsonFiles.push({
                packIndex: single.subpack.packIndex,
                zipPath: rootFolderName + "/" + single.fileObj.relPath,
                parsedValue: pSingle.value,
                alwaysRewrite: pSingle.wasSanitized,
                rawBytes: single.fileObj.bytes
              });
              return;
            }
          } else {
            report.warnings.push("Preserved malformed JSON as raw bytes: " + single.subpack.packName + " → " + single.fileObj.relPath);
          }
        }
        safeAddToZip(rootFolderName + "/" + single.fileObj.relPath, single.fileObj.bytes);
      }

      // Resolve non-registry paths using Conflict Center & Make Compatible rules
      nonRegistryPathGroups.forEach(function (entries, lp) {
        if (entries.length === 1) {
          processSingleEntry(entries[0], lp);
          return;
        }

        // Deduplicate multiple entries by packIndex
        var byPack = new Map();
        for (var e = 0; e < entries.length; e++) {
          if (!byPack.has(entries[e].subpack.packIndex)) {
            byPack.set(entries[e].subpack.packIndex, entries[e]);
          }
        }
        var unique = Array.from(byPack.values());
        if (unique.length === 1) {
          processSingleEntry(unique[0], lp);
          return;
        }

        // Byte-identical auto-dedup
        var sig0 = unique[0].fileObj.size + ":" + unique[0].fileObj.crc32;
        if (unique.every(function (u) { return (u.fileObj.size + ":" + u.fileObj.crc32) === sig0; })) {
          report.autoDedupedCount += (unique.length - 1);
          safeAddToZip(rootFolderName + "/" + unique[0].fileObj.relPath, unique[0].fileObj.bytes);
          return;
        }

        // Vanilla / player.json intelligent deep merge if enabled and not explicitly overridden by user
        var conflictId = scopeName + "::" + lp;
        var chosenAction = fileResolutions[conflictId];

        if (!chosenAction && isVanillaOverridePath(lp) && enabledFixes.has("PLAYER_VANILLA_MERGE")) {
          var accum = null;
          // Merge lowest priority -> highest priority so Priority #1 scalar keys win while preserving all animations/events/groups
          for (var pi = unique.length - 1; pi >= 0; pi--) {
            var parsedPlayer = tryParseJsonc(decodeFileText(unique[pi].fileObj));
            if (parsedPlayer.ok && parsedPlayer.value) {
              accum = accum ? mergePlayerEntityJson(accum, parsedPlayer.value) : parsedPlayer.value;
            }
          }
          if (accum) {
            safeAddToZip(rootFolderName + "/" + unique[0].fileObj.relPath, encodeTextUtf8(JSON.stringify(accum, null, 2)));
            report.mergedJsonCount++;
            return;
          }
        }

        if (chosenAction === "SKIP") {
          report.skippedConflictsCount++;
          return;
        }

        // Resolve identifier conflict AUTO_PREFIX before KEEP_ALL_RENAMED so overlapping definitions never keep duplicate IDs
        var winner = unique[0];
        var matchedPackWinner = false;
        if (chosenAction && chosenAction.indexOf("PACK:") === 0) {
          var winIdx = parseInt(chosenAction.slice("PACK:".length), 10);
          var matched = unique.find(function (u) { return u.subpack.packIndex === winIdx; });
          if (matched) {
            winner = matched;
            matchedPackWinner = true;
          }
        }

        if (lp.endsWith(".json")) {
          var pWin = tryParseJsonc(decodeFileText(winner.fileObj));
          if (pWin.ok && pWin.value) {
            var exWin = extractBedrockIdentifier(pWin.value, winner.fileObj.relPath);
            if (exWin && exWin.id) {
              var idk = scopeName + "::" + exWin.kind + "::" + exWin.id.toLowerCase();
              if (idResolutions[idk] === "AUTO_PREFIX") {
                report.idWinnersChosen++;
                if (chosenAction === "KEEP_ALL_RENAMED") {
                  report.renamedConflictsCount++;
                }
                for (var ai = 0; ai < unique.length; ai++) {
                  var uItem = unique[ai];
                  var pItem = tryParseJsonc(decodeFileText(uItem.fileObj));
                  if (pItem.ok && pItem.value) {
                    report.mergedJsonCount++;
                    var exItem = extractBedrockIdentifier(pItem.value, uItem.fileObj.relPath);
                    if (exItem && exItem.id) {
                      var prefixed = ai === 0 ? exItem.id : applyIdPrefix(exItem.id, uItem.subpack.nsPrefix);
                      if (ai > 0) {
                        rewriteIdentifierInParsedJson(pItem.value, exItem, prefixed);
                        globalIdRenames.push({ packIndex: uItem.subpack.packIndex, fromId: exItem.id, toId: prefixed });
                      }
                      var slashP = uItem.fileObj.relPath.lastIndexOf("/");
                      var dP = slashP >= 0 ? uItem.fileObj.relPath.slice(0, slashP + 1) : "";
                      var fP = slashP >= 0 ? uItem.fileObj.relPath.slice(slashP + 1) : uItem.fileObj.relPath;
                      var outRel = ai === 0 ? uItem.fileObj.relPath : (dP + uItem.subpack.nsPrefix + "_" + fP);
                      deferredJsonFiles.push({
                        packIndex: uItem.subpack.packIndex,
                        zipPath: rootFolderName + "/" + outRel,
                        parsedValue: pItem.value,
                        alwaysRewrite: true,
                        rawBytes: uItem.fileObj.bytes
                      });
                    } else {
                      safeAddToZip(rootFolderName + "/" + uItem.fileObj.relPath, uItem.fileObj.bytes);
                    }
                  }
                }
                return;
              } else if (idResolutions[idk] && idResolutions[idk].indexOf("PACK:") === 0) {
                var idWinIdx = parseInt(idResolutions[idk].slice("PACK:".length), 10);
                var idMatch = unique.find(function (u) { return u.subpack.packIndex === idWinIdx; });
                if (idMatch) {
                  winner = idMatch;
                  report.idWinnersChosen++;
                }
              }
            }
          }
        }

        if (chosenAction === "KEEP_ALL_RENAMED") {
          report.renamedConflictsCount++;
          // Winner (highest priority = index 0) keeps original path; others get prefixed path & recorded for relinking
          for (var r = 0; r < unique.length; r++) {
            var item = unique[r];
            if (r === 0) {
              safeAddToZip(rootFolderName + "/" + item.fileObj.relPath, item.fileObj.bytes);
            } else {
              var relPath = item.fileObj.relPath;
              var slashIdx = relPath.lastIndexOf("/");
              var dirPart = slashIdx >= 0 ? relPath.slice(0, slashIdx + 1) : "";
              var baseFile = slashIdx >= 0 ? relPath.slice(slashIdx + 1) : relPath;
              var renamedRel = dirPart + item.subpack.nsPrefix + "_" + baseFile;
              safeAddToZip(rootFolderName + "/" + renamedRel, item.fileObj.bytes);
              globalAssetRenames.push({
                scope: scopeName,
                packIndex: item.subpack.packIndex,
                fromRel: relPath,
                toRel: renamedRel
              });
            }
          }
          return;
        }

        if (matchedPackWinner) {
          report.textureWinnersChosen++;
        }
        if (lp.endsWith(".json")) {
          var pWinner = tryParseJsonc(decodeFileText(winner.fileObj));
          if (pWinner.ok) {
            report.mergedJsonCount++;
            if (isCrossPropagatableJsonPath(lp) || pWinner.wasSanitized) {
              deferredJsonFiles.push({
                packIndex: winner.subpack.packIndex,
                zipPath: rootFolderName + "/" + winner.fileObj.relPath,
                parsedValue: pWinner.value,
                alwaysRewrite: pWinner.wasSanitized,
                rawBytes: winner.fileObj.bytes
              });
              return;
            }
          }
        }
        safeAddToZip(rootFolderName + "/" + winner.fileObj.relPath, winner.fileObj.bytes);
      });

      // Relink texture atlases per owning packIndex from lowest priority -> highest priority so Priority #1 wins collisions
      if (itemTextureSlices.length > 0) {
        itemTextureJson = { resource_pack_name: "vanilla", texture_name: "atlas.items", texture_data: {} };
        for (var its = itemTextureSlices.length - 1; its >= 0; its--) {
          var slice = itemTextureSlices[its];
          if (enabledFixes.has("ASSET_CASE_RELINK")) {
            relinkTextureAtlas(slice.value, actualCaseLookup, globalAssetRenames.filter(function (r) { return r.packIndex === slice.packIndex; }));
          }
          itemTextureJson = deepMergeObjects(itemTextureJson, slice.value);
        }
      }
      if (terrainTextureSlices.length > 0) {
        terrainTextureJson = { resource_pack_name: "vanilla", texture_name: "atlas.terrain", padding: 8, num_mip_levels: 4, texture_data: {} };
        for (var tts = terrainTextureSlices.length - 1; tts >= 0; tts--) {
          var tSlice = terrainTextureSlices[tts];
          if (enabledFixes.has("ASSET_CASE_RELINK")) {
            relinkTextureAtlas(tSlice.value, actualCaseLookup, globalAssetRenames.filter(function (r) { return r.packIndex === tSlice.packIndex; }));
          }
          terrainTextureJson = deepMergeObjects(terrainTextureJson, tSlice.value);
        }
      }

      // Propagate renamed IDs across registries, deferred entity/recipe/loot/attachable JSONs, and .lang
      var doIdProp = enabledFixes.has("ID_PREFIX_PROPAGATE") && globalIdRenames.length > 0;
      var doAssetProp = enabledFixes.has("ASSET_CASE_RELINK") && globalAssetRenames.length > 0;

      for (var dj = 0; dj < deferredJsonFiles.length; dj++) {
        var dItem = deferredJsonFiles[dj];
        var changed = dItem.alwaysRewrite;
        var currentObj = dItem.parsedValue;
        if (doIdProp) {
          var idMapForPack = buildIdRenameMapForPack(globalIdRenames, dItem.packIndex);
          if (idMapForPack) {
            var nextObjId = replaceStringsDeep(currentObj, idMapForPack);
            if (nextObjId.changed) {
              currentObj = nextObjId.value;
              changed = true;
            }
          }
        }
        if (doAssetProp) {
          var assetMapForPack = buildAssetRenameMapForPack(globalAssetRenames, dItem.packIndex);
          if (assetMapForPack) {
            var nextObjAsset = replaceStringsDeep(currentObj, assetMapForPack);
            if (nextObjAsset.changed) {
              currentObj = nextObjAsset.value;
              changed = true;
            }
          }
        }
        if (changed) {
          safeAddToZip(dItem.zipPath, encodeTextUtf8(JSON.stringify(currentObj, null, 2)));
        } else {
          safeAddToZip(dItem.zipPath, dItem.rawBytes);
        }
      }

      if (doIdProp) {
        if (blocksJson) blocksJson = propagateIdRenamesInObject(blocksJson, globalIdRenames);
        langMaps.forEach(function (lmBucket) {
          var lm = lmBucket.map;
          globalIdRenames.forEach(function (pair) {
            var packLang = langEntriesByPack.get(pair.packIndex);
            var itemVal = (packLang && packLang.get("item." + pair.fromId + ".name")) || lm.get("item." + pair.fromId + ".name");
            if (itemVal !== undefined) {
              lm.set("item." + pair.toId + ".name", itemVal);
            }
            var tileVal = (packLang && packLang.get("tile." + pair.fromId + ".name")) || lm.get("tile." + pair.fromId + ".name");
            if (tileVal !== undefined) {
              lm.set("tile." + pair.toId + ".name", tileVal);
            }
            var entityVal = (packLang && packLang.get("entity." + pair.fromId + ".name")) || lm.get("entity." + pair.fromId + ".name");
            if (entityVal !== undefined) {
              lm.set("entity." + pair.toId + ".name", entityVal);
            }
          });
        });
      }

      // Write merged registries
      if (blocksJson) safeAddToZip(rootFolderName + "/blocks.json", encodeTextUtf8(JSON.stringify(blocksJson, null, 2)));
      if (itemTextureJson) safeAddToZip(rootFolderName + "/textures/item_texture.json", encodeTextUtf8(JSON.stringify(itemTextureJson, null, 2)));
      if (terrainTextureJson) safeAddToZip(rootFolderName + "/textures/terrain_texture.json", encodeTextUtf8(JSON.stringify(terrainTextureJson, null, 2)));
      if (flipbookJson) safeAddToZip(rootFolderName + "/textures/flipbook_textures.json", encodeTextUtf8(JSON.stringify(flipbookJson, null, 2)));
      if (soundsJson) safeAddToZip(rootFolderName + "/sounds.json", encodeTextUtf8(JSON.stringify(soundsJson, null, 2)));
      if (soundDefsJson) safeAddToZip(rootFolderName + "/sounds/sound_definitions.json", encodeTextUtf8(JSON.stringify(soundDefsJson, null, 2)));
      if (biomesClientJson) safeAddToZip(rootFolderName + "/biomes_client.json", encodeTextUtf8(JSON.stringify(biomesClientJson, null, 2)));
      if (uiDefsJson) safeAddToZip(rootFolderName + "/ui/_ui_defs.json", encodeTextUtf8(JSON.stringify(uiDefsJson, null, 2)));
      if (globalVarsJson) safeAddToZip(rootFolderName + "/ui/_global_variables.json", encodeTextUtf8(JSON.stringify(globalVarsJson, null, 2)));
      if (languagesSet.size > 0) {
        safeAddToZip(rootFolderName + "/texts/languages.json", encodeTextUtf8(JSON.stringify(Array.from(languagesSet), null, 2)));
      }
      langMaps.forEach(function (lmBucket) {
        safeAddToZip(rootFolderName + "/" + lmBucket.relPath, encodeTextUtf8(serializeLangMap(lmBucket.map)));
      });
      if (packIconBytes) {
        safeAddToZip(rootFolderName + "/pack_icon.png", packIconBytes);
      }

      // Generate unified Script API barrel if BP has active script entries
      var uniqueBarrel = Array.from(new Set(barrelImports));
      var finalScriptEntry = null;
      if (scopeName === "BP" && uniqueBarrel.length > 0) {
        if (uniqueBarrel.length === 1 && !enabledFixes.has("SCRIPT_ISOLATE_BARREL")) {
          finalScriptEntry = "scripts/" + uniqueBarrel[0].replace(/^\.\//, "");
        } else {
          var barrelLines = [
            "// Auto-generated by MCForge Offline Addon Merger",
            "// Isolates and loads merged Behavior Pack script entry points safely."
          ];
          for (var bi = 0; bi < uniqueBarrel.length; bi++) {
            barrelLines.push("import " + JSON.stringify(uniqueBarrel[bi]) + ";");
          }
          safeAddToZip(rootFolderName + "/scripts/mcforge_entry.js", encodeTextUtf8(barrelLines.join("\n") + "\n"));
          finalScriptEntry = "scripts/mcforge_entry.js";
          report.scriptBarrelGenerated = true;
        }
      }

      var headerUuid = enabledFixes.has("MANIFEST_UUID_LINK") ? generateUuidV4() : (subpacks[0].headerUuid || generateUuidV4());
      var moduleType = scopeName === "BP" ? "data" : "resources";
      var modules = [
        {
          description: "MCForge Merged " + (scopeName === "BP" ? "Behavior" : "Resource") + " Module",
          type: moduleType,
          uuid: generateUuidV4(),
          version: [1, 0, 0]
        }
      ];
      if (scopeName === "BP" && finalScriptEntry) {
        modules.push({
          description: "MCForge Unified Script Module",
          type: "script",
          language: "javascript",
          uuid: generateUuidV4(),
          version: [1, 0, 0],
          entry: finalScriptEntry
        });
      }

      var manifestDependencies = [];
      combinedScriptDeps.forEach(function (ver, modName) {
        manifestDependencies.push({
          module_name: modName,
          version: ver
        });
      });

      var manifestObj = {
        format_version: 2,
        header: {
          name: (config.outputPackName || "MCForge Merged Addon") + " (" + scopeName + ")",
          description: "Merged cleanly offline by MCForge (" + subpacks.length + " " + scopeName + " sub-packs combined).",
          uuid: headerUuid,
          version: [1, 0, 0],
          min_engine_version: enabledFixes.has("ENGINE_VERSION_ALIGN") ? targetEngineVersion : subpacks[0].minEngineVersion
        },
        modules: modules
      };
      if (manifestDependencies.length > 0) {
        manifestObj.dependencies = manifestDependencies;
      }
      if (mergedCapabilities.size > 0) {
        manifestObj.capabilities = Array.from(mergedCapabilities);
      }

      return {
        rootFolderName: rootFolderName,
        headerUuid: headerUuid,
        manifestObj: manifestObj
      };
    }

    if (onProgress) onProgress(48, "Merging Behavior Pack registries & scripts...");
    var bpResult = mergeScope(bpSubpacks, "BP", "merged_bp");
    // Free BP subpack binary payloads promptly
    bpSubpacks.forEach(function (s) { s.files.clear(); });

    if (onProgress) onProgress(64, "Merging Resource Pack textures & registries...");
    var rpResult = mergeScope(rpSubpacks, "RP", "merged_rp");
    rpSubpacks.forEach(function (s) { s.files.clear(); });

    // Bidirectionally link BP <-> RP dependencies when Make Compatible is enabled
    if (bpResult && rpResult && enabledFixes.has("MANIFEST_UUID_LINK")) {
      if (!bpResult.manifestObj.dependencies) bpResult.manifestObj.dependencies = [];
      bpResult.manifestObj.dependencies.push({
        uuid: rpResult.headerUuid,
        version: [1, 0, 0]
      });
      if (!rpResult.manifestObj.dependencies) rpResult.manifestObj.dependencies = [];
      rpResult.manifestObj.dependencies.push({
        uuid: bpResult.headerUuid,
        version: [1, 0, 0]
      });
    }

    if (bpResult) {
      safeAddToZip(bpResult.rootFolderName + "/manifest.json", encodeTextUtf8(JSON.stringify(bpResult.manifestObj, null, 2)));
    }
    if (rpResult) {
      safeAddToZip(rpResult.rootFolderName + "/manifest.json", encodeTextUtf8(JSON.stringify(rpResult.manifestObj, null, 2)));
    }

    report.deepMergedRegistries = Array.from(new Set(report.deepMergedRegistries));
    report.writtenEntryCount = writtenPaths.size;

    if (onProgress) onProgress(76, "Streaming final .mcaddon archive...");

    var totalBytesOut = 0;
    await new Promise(function (resolve, reject) {
      try {
        outZip.generateInternalStream({
          type: "uint8array",
          streamFiles: true,
          compression: "DEFLATE",
          compressionOptions: { level: 6 }
        })
          .on("data", function (chunk, metadata) {
            totalBytesOut += chunk.length;
            if (onChunkBase64) {
              onChunkBase64(uint8ToBase64(chunk));
            }
            if (onProgress && metadata && typeof metadata.percent === "number") {
              var pct = 76 + Math.round((metadata.percent / 100) * 23);
              onProgress(Math.min(99, pct), "Compressing " + (metadata.currentFile || "addon") + "...");
            }
          })
          .on("error", function (err) {
            reject(err);
          })
          .on("end", function () {
            resolve();
          })
          .resume();
      } catch (err) {
        reject(err);
      }
    });

    report.outputSizeBytes = totalBytesOut;
    if (onProgress) onProgress(100, "Merge complete!");
    return report;
  }

  function applyIdPrefix(identifier, prefix) {
    var parts = String(identifier || "").split(":");
    if (parts.length === 2) {
      return parts[0] + ":" + prefix + "_" + parts[1];
    }
    return prefix + "_" + identifier;
  }

  function rewriteIdentifierInParsedJson(jsonObj, extractedMeta, newId) {
    if (!jsonObj || typeof jsonObj !== "object") return;
    if (extractedMeta.kind === "entity" && jsonObj["minecraft:entity"] && jsonObj["minecraft:entity"].description) {
      jsonObj["minecraft:entity"].description.identifier = newId;
    } else if (extractedMeta.kind === "block" && jsonObj["minecraft:block"] && jsonObj["minecraft:block"].description) {
      jsonObj["minecraft:block"].description.identifier = newId;
    } else if (extractedMeta.kind === "item" && jsonObj["minecraft:item"] && jsonObj["minecraft:item"].description) {
      jsonObj["minecraft:item"].description.identifier = newId;
    } else if (extractedMeta.kind === "attachable" && jsonObj["minecraft:attachable"] && jsonObj["minecraft:attachable"].description) {
      jsonObj["minecraft:attachable"].description.identifier = newId;
    } else if (extractedMeta.kind === "spawn_rule" && jsonObj["minecraft:spawn_rules"] && jsonObj["minecraft:spawn_rules"].description) {
      jsonObj["minecraft:spawn_rules"].description.identifier = newId;
    }
  }

  function propagateIdRenamesInObject(obj, renames) {
    var next = Object.assign({}, obj);
    for (var i = 0; i < renames.length; i++) {
      var r = renames[i];
      if (Object.prototype.hasOwnProperty.call(next, r.fromId) && !Object.prototype.hasOwnProperty.call(next, r.toId)) {
        next[r.toId] = next[r.fromId];
      }
    }
    return next;
  }

  function isCrossPropagatableJsonPath(lowerPath) {
    return (
      lowerPath.indexOf("entities/") === 0 ||
      lowerPath.indexOf("entity/") === 0 ||
      lowerPath.indexOf("blocks/") === 0 ||
      lowerPath.indexOf("items/") === 0 ||
      lowerPath.indexOf("attachables/") === 0 ||
      lowerPath.indexOf("recipes/") === 0 ||
      lowerPath.indexOf("loot_tables/") === 0 ||
      lowerPath.indexOf("spawn_rules/") === 0 ||
      lowerPath.indexOf("render_controllers/") === 0
    );
  }

  function buildIdRenameMapForPack(renames, packIndex) {
    var map = null;
    for (var i = 0; i < renames.length; i++) {
      if (renames[i].packIndex !== packIndex) continue;
      if (!map) map = Object.create(null);
      map[renames[i].fromId] = renames[i].toId;
    }
    return map;
  }

  function buildAssetRenameMapForPack(renames, packIndex) {
    var map = null;
    for (var i = 0; i < renames.length; i++) {
      var r = renames[i];
      if (r.packIndex !== packIndex) continue;
      if (!map) map = Object.create(null);
      map[r.fromRel] = r.toRel;
      var fromNoExt = r.fromRel.replace(/\.(png|tga|jpg|jpeg|wav|ogg|fsb)$/i, "");
      var toNoExt = r.toRel.replace(/\.(png|tga|jpg|jpeg|wav|ogg|fsb)$/i, "");
      map[fromNoExt] = toNoExt;
    }
    return map;
  }

  function replaceStringsDeep(node, renameMap) {
    if (typeof node === "string") {
      if (Object.prototype.hasOwnProperty.call(renameMap, node)) {
        return { value: renameMap[node], changed: true };
      }
      return { value: node, changed: false };
    }
    if (Array.isArray(node)) {
      var arrChanged = false;
      var nextArr = new Array(node.length);
      for (var i = 0; i < node.length; i++) {
        var res = replaceStringsDeep(node[i], renameMap);
        nextArr[i] = res.value;
        if (res.changed) arrChanged = true;
      }
      return { value: arrChanged ? nextArr : node, changed: arrChanged };
    }
    if (node && typeof node === "object") {
      var objChanged = false;
      var keys = Object.keys(node);
      var nextObj = {};
      for (var k = 0; k < keys.length; k++) {
        var key = keys[k];
        var nextKey = Object.prototype.hasOwnProperty.call(renameMap, key) ? renameMap[key] : key;
        if (nextKey !== key) objChanged = true;
        var valRes = replaceStringsDeep(node[key], renameMap);
        nextObj[nextKey] = valRes.value;
        if (valRes.changed) objChanged = true;
      }
      return { value: objChanged ? nextObj : node, changed: objChanged };
    }
    return { value: node, changed: false };
  }

  function relinkTextureAtlas(atlasJson, actualCaseLookup, assetRenames) {
    if (!atlasJson || !atlasJson.texture_data || typeof atlasJson.texture_data !== "object") return;
    var renameByLowerFrom = new Map();
    for (var r = 0; r < assetRenames.length; r++) {
      var ren = assetRenames[r];
      var fromNoExt = ren.fromRel.replace(/\.(png|tga|jpg|jpeg)$/i, "").toLowerCase();
      var toNoExt = ren.toRel.replace(/\.(png|tga|jpg|jpeg)$/i, "");
      renameByLowerFrom.set(fromNoExt, toNoExt);
    }

    function fixPath(rawStr) {
      if (typeof rawStr !== "string") return rawStr;
      var cleaned = normalizePath(rawStr).replace(/\.(png|tga|jpg|jpeg)$/i, "");
      var renamed = renameByLowerFrom.get(cleaned.toLowerCase());
      if (renamed) {
        return renamed;
      }
      var candExts = [".png", ".tga", ".jpg"];
      for (var c = 0; c < candExts.length; c++) {
        var actual = actualCaseLookup.get((cleaned + candExts[c]).toLowerCase());
        if (actual) {
          return actual.replace(/\.(png|tga|jpg|jpeg)$/i, "");
        }
      }
      return cleaned;
    }

    Object.keys(atlasJson.texture_data).forEach(function (shortKey) {
      var entry = atlasJson.texture_data[shortKey];
      if (!entry) return;
      if (typeof entry.textures === "string") {
        entry.textures = fixPath(entry.textures);
      } else if (Array.isArray(entry.textures)) {
        entry.textures = entry.textures.map(function (t) {
          if (typeof t === "string") return fixPath(t);
          if (t && typeof t.path === "string") {
            return Object.assign({}, t, { path: fixPath(t.path) });
          }
          return t;
        });
      }
    });
  }

  var api = {
    analyzePacks: analyzePacks,
    executeMerge: executeMerge,
    sanitizeJsonc: sanitizeJsonc,
    tryParseJsonc: tryParseJsonc,
    normalizeVersionTuple: normalizeVersionTuple,
    compareVersions: compareVersions,
    generateUuidV4: generateUuidV4,
    mergePlayerEntityJson: mergePlayerEntityJson
  };

  root.MCForgeMergerEngine = api;
  if (typeof module !== "undefined" && module.exports) {
    module.exports = api;
  }
})(typeof window !== "undefined" ? window : globalThis);
