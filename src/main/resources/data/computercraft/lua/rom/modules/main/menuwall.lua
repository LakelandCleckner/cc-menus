-- menuwall: mirrors a Menu Terminal's layout onto a Tom's Peripherals GPU wall (display only).
--
--   local menuwall = require("menuwall")
--   parallel.waitForAny(myProgram, function() menuwall.run(terminal, gpu) end)
--
-- opts (all optional):
--   player   = name   whose view to show (tab, text boxes, inventory, grid scroll/search). Default: first viewer.
--   scale    = n      pixel scale (default: biggest whole number that fits, at least 1)
--   res      = n      pixels per monitor block, 16-64 (default 64, Tom's maximum)
--   interval = s      how often to check for changes (default 0.25)
--   icons    = path   folder of /tmicons icons (default "icons")
--   bg       = argb   colour around the panel (default black)
--   idle     = fn(gpu, w, h)  called to draw instead when nobody has the menu open (optional)
--   split    = false  show only the first viewer instead of splitting the wall when several players use the menu
local M = {}

local PAL = { 0xF0F0F0, 0xF2B233, 0xE57FD8, 0x99B2F2, 0xDEDE6C, 0x7FCC19, 0xF2B2CC, 0x4C4C4C,
              0x999999, 0x4C99B2, 0xB266E5, 0x3366CC, 0x7F664C, 0x57A64E, 0xCC4C4C, 0x111111 }

local THEMES = {
  vanilla = { bg = 0xFFC6C6C6, light = 0xFFFFFFFF, dark = 0xFF555555, border = 0xFF000000, slotBg = 0xFF8B8B8B,
              slotDark = 0xFF373737, slotLight = 0xFFFFFFFF, text = 0xFF404040, tabOff = 0xFFA8A8A8, dim = 0xFF505050 },
  dark    = { bg = 0xFF2B2D31, light = 0xFF45474E, dark = 0xFF18191C, border = 0xFF0B0B0C, slotBg = 0xFF17181C,
              slotDark = 0xFF0E0F11, slotLight = 0xFF3C3E44, text = 0xFFE6E6E6, tabOff = 0xFF1F2023, dim = 0xFFA0A0A0 },
}

local function color(v, def)
  if type(v) == "number" then
    if v > 0 and v <= 0x8000 and math.floor(v) == v then
      local b = math.log(v, 2)
      if math.floor(b + 0.5) == b then return 0xFF000000 + PAL[b + 1] end
    end
    if v <= 0xFFFFFF then return 0xFF000000 + v end
    return v
  elseif type(v) == "string" then
    local h = v:gsub("^#", "")
    local n = tonumber(h, 16)
    if n then return #h <= 6 and 0xFF000000 + n or n end
  end
  return def
end

local function clean(s) return (tostring(s or ""):gsub("[\0-\31\127]", " "):gsub("\194?\167.", "")) end

-- icons from /tmicons (palette + RLE 16x16)
local function iconLoader(dir)
  local cache, n = {}, 0
  return function(name)
    local c = cache[name]
    if c ~= nil then return c or nil end
    if n > 600 then cache, n = {}, 0 end
    n = n + 1
    local ns, path = tostring(name):match("^([^:]+):(.+)$")
    local p = ns and (dir .. "/" .. ns .. "/" .. path .. ".bin")
    local f = p and fs.exists(p) and fs.open(p, "rb")
    if not f then cache[name] = false; return nil end
    local s = f.readAll(); f.close()
    if type(s) ~= "string" or s:byte(1) ~= 84 then cache[name] = false; return nil end
    local cnt, pal = s:byte(2), {}
    for i = 0, cnt - 1 do local q = 3 + i * 3; pal[i] = 0xFF000000 + s:byte(q) * 65536 + s:byte(q + 1) * 256 + s:byte(q + 2) end
    local out, o, q = {}, 1, 3 + cnt * 3
    while o <= 256 and q < #s do
      local run, idx = s:byte(q), s:byte(q + 1)
      for _ = 1, run do if o <= 256 then out[o] = pal[idx] or pal[0]; o = o + 1 end end
      q = q + 2
    end
    if o <= 256 then cache[name] = false; return nil end
    cache[name] = out
    return out
  end
end

local function widgets(l)
  local out = {}
  for _, w in ipairs(l) do if type(w) == "table" then out[#out + 1] = w end end
  if type(l.widgets) == "table" then for _, w in ipairs(l.widgets) do if type(w) == "table" then out[#out + 1] = w end end end
  return out
end

local function tabText(t) if type(t) == "table" then return clean(t.text or "") end return clean(t) end

local function tabRects(w)
  local out, x, y = {}, w.x or 0, w.y or 0
  local h = w.h or 18
  for _, t in ipairs(w.tabs or {}) do
    local txt = tabText(t)
    local icon = type(t) == "table" and t.item
    local tw = w.tabWidth or ((#txt > 0 and #txt * 6 or 0) + (icon and 18 or 0) + 10)
    out[#out + 1] = { x, y, tw, h }
    if w.vertical then y = y + h + 1 else x = x + tw + 1 end
  end
  return out
end

-- slot positions (frame top-left, panel coords) for a slots widget
local function slotPositions(w)
  local x, y, src, out = w.x or 0, w.y or 0, w.source or "player", {}
  if src == "player" then
    for r = 0, 2 do for c = 0, 8 do out[#out + 1] = { x + c * 18, y + r * 18 } end end
    for c = 0, 8 do out[#out + 1] = { x + c * 18, y + 58 } end
  elseif src == "main" then
    for r = 0, 2 do for c = 0, 8 do out[#out + 1] = { x + c * 18, y + r * 18 } end end
  elseif src == "hotbar" then
    for c = 0, 8 do out[#out + 1] = { x + c * 18, y } end
  elseif src == "armor" then
    local h = (w.cols or 1) > 1
    for k = 0, 3 do out[#out + 1] = { x + (h and k * 18 or 0), y + (h and 0 or k * 18) } end
  elseif src == "offhand" then
    out[1] = { x, y }
  else
    local cols, rows = math.max(1, w.cols or 9), math.max(1, w.rows or 3)
    local count = w.count or cols * rows
    for k = 0, count - 1 do out[#out + 1] = { x + (k % cols) * 18, y + math.floor(k / cols) * 18 } end
  end
  return out
end

local function shortCount(n)
  if n < 1000 then return tostring(n) end
  if n < 1e6 then return (n < 1e4 and string.format("%.1fk", n / 1e3) or math.floor(n / 1e3) .. "k"):gsub("%.0k", "k") end
  return (n < 1e7 and string.format("%.1fM", n / 1e6) or math.floor(n / 1e6) .. "M"):gsub("%.0M", "M")
end

local function drawInto(gpu, layout, view, opts, RX, RY, RW, RH)
  opts = opts or {}
  local icon = opts._icons or iconLoader(opts.icons or "icons")
  opts._icons = icon
  local th = THEMES[layout.theme == "dark" and "dark" or "vanilla"]
  local W, H = layout.width or 176, layout.height or 166
  local ws = widgets(layout)

  local tabsW
  for _, w in ipairs(ws) do if w.type == "tabs" then tabsW = w; break end end
  local function shown(w)
    if w.visible == false then return false end
    if w.page and tabsW then return w.page == (view.tab or tabsW.selected or 1) end
    return true
  end

  -- bounding box (tabs etc. may sit outside the panel)
  local x0, y0, x1, y1 = 0, 0, W, H
  for _, w in ipairs(ws) do
    if shown(w) then
      local wx, wy = w.x or 0, w.y or 0
      local ww, wh = w.w or 16, w.h or 16
      if w.type == "crafting" then ww, wh = 120, 54 end
      if w.type == "itemgrid" then ww, wh = (w.cols or 9) * 18 + (w.scrollbar == false and 0 or 16), (w.rows or 6) * 18 end
      if w.type == "tabs" then for _, r in ipairs(tabRects(w)) do x1 = math.max(x1, r[1] + r[3]); y1 = math.max(y1, r[2] + r[4]); x0 = math.min(x0, r[1]); y0 = math.min(y0, r[2]) end
      else x0, y0 = math.min(x0, wx), math.min(y0, wy); x1, y1 = math.max(x1, wx + ww), math.max(y1, wy + wh) end
    end
  end
  local pw, ph = RW, RH
  local bw, bh = x1 - x0, y1 - y0
  -- fill the wall: any scale (not just whole numbers), keeping the menu's shape, centred
  -- whole-number scale only, never below 1 (the original 1.0 behaviour; fractions garble Tom's text)
  local k = opts.scale or math.max(1, math.floor(math.min(pw / bw, ph / bh)))
  local ox = RX + math.floor((pw - bw * k) / 2) - x0 * k
  local oy = RY + math.floor((ph - bh * k) / 2) - y0 * k
  local ik = math.max(1, math.floor(k))                 -- icon pixel size
  local fl = math.floor

  -- clip box (1-based, inclusive): this pane, and never outside the GPU (Tom's throws "Out of boundary")
  local gw, gh = gpu.getSize()
  local cx0, cy0 = math.max(1, RX), math.max(1, RY)
  local cx1, cy1 = math.min(gw, RX + RW - 1), math.min(gh, RY + RH - 1)
  local function R(x, y, w, h, c)
    if w <= 0 or h <= 0 then return end
    local ax, ay = fl(ox + x * k), fl(oy + y * k)
    local bx, by = fl(ox + (x + w) * k), fl(oy + (y + h) * k)
    if ax < cx0 then ax = cx0 end
    if ay < cy0 then ay = cy0 end
    if bx > cx1 + 1 then bx = cx1 + 1 end
    if by > cy1 + 1 then by = cy1 + 1 end
    if bx > ax and by > ay then pcall(gpu.filledRectangle, ax, ay, bx - ax, by - ay, c) end
  end
  -- 16x16 icon at pixel scale s, cropped to the clip box
  local function B(px, py, s, data)
    local c0, r0 = 0, 0
    local c1, r1 = 15, 15
    while c0 <= 15 and px + c0 * s < cx0 do c0 = c0 + 1 end
    while r0 <= 15 and py + r0 * s < cy0 do r0 = r0 + 1 end
    while c1 >= 0 and px + (c1 + 1) * s - 1 > cx1 do c1 = c1 - 1 end
    while r1 >= 0 and py + (r1 + 1) * s - 1 > cy1 do r1 = r1 - 1 end
    if c1 < c0 or r1 < r0 then return end
    if c0 == 0 and r0 == 0 and c1 == 15 and r1 == 15 then pcall(gpu.drawBuffer, px, py, 16, s, table.unpack(data)); return end
    local sub, n = {}, 0
    for r = r0, r1 do for c = c0, c1 do n = n + 1; sub[n] = data[r * 16 + c + 1] end end
    pcall(gpu.drawBuffer, px + c0 * s, py + r0 * s, c1 - c0 + 1, s, table.unpack(sub, 1, n))
  end
  local function T(x, y, s, c, size)
    local sz = math.max(1, fl((size or 1) * k + 0.25))
    -- keep text centred on where it would sit at exact scale
    local dy = fl((8 * (size or 1) * k - 8 * sz) / 2)
    local tx, ty, txt = fl(ox + x * k), fl(oy + y * k) + math.max(0, dy), clean(s)
    if ty < cy0 or ty + 8 * sz - 1 > cy1 then return end
    -- drop characters that would fall outside the clip box (about 6 px per char at size 1)
    local cw = 6 * sz
    while #txt > 0 and tx < cx0 do txt = txt:sub(2); tx = tx + cw end
    local fit = math.floor((cx1 - tx + 1) / cw)
    if fit < #txt then txt = txt:sub(1, math.max(0, fit)) end
    if #txt > 0 then pcall(gpu.drawText, tx, ty, txt, c, -1, sz, 1) end
  end
  local function panel(x, y, w, h, bg, light, dark, border)
    R(x + 1, y, w - 2, 1, border); R(x + 1, y + h - 1, w - 2, 1, border); R(x, y + 1, 1, h - 2, border); R(x + w - 1, y + 1, 1, h - 2, border)
    R(x + 1, y + 1, w - 2, h - 2, bg)
    if w > 6 and h > 6 then
      R(x + 1, y + 1, w - 4, 2, light); R(x + 1, y + 1, 2, h - 4, light)
      R(x + 3, y + h - 3, w - 4, 2, dark); R(x + w - 3, y + 3, 2, h - 4, dark)
      R(x + 3, y + 3, w - 6, h - 6, bg)
    end
  end
  local function bevel(x, y, w, h, dark, light, fill) R(x, y, w, h, dark); R(x + 1, y + 1, w - 1, h - 1, light); R(x + 1, y + 1, w - 2, h - 2, fill) end
  local function item(x, y, name, count, countText)
    local ic = icon(name)
    local d = fl((16 * k - 16 * ik) / 2)
    if ic then B(fl(ox + x * k) + d, fl(oy + y * k) + d, ik, ic)
    else R(x + 2, y + 2, 12, 12, 0xFF5A5C63); T(x + 3, y + 4, (tostring(name):match(":(.)") or "?"):upper(), 0xFFFFFFFF) end
    local ct = countText or ((count or 1) > 1 and shortCount(count))
    if ct then T(x + 17 - #ct * 6, y + 9, ct, 0xFFFFFFFF) end
  end

  local bg = color(layout.bg, th.bg)
  if layout.panel ~= false then panel(0, 0, W, H, bg, th.light, th.dark, th.border) end
  if layout.showTitle ~= false and layout.title then T(layout.titleX or 8, layout.titleY or 6, layout.title, color(layout.titleColor, th.text)) end

  for _, w in ipairs(ws) do
    if shown(w) then
      local x, y, ww, hh = w.x or 0, w.y or 0, w.w or 16, w.h or 16
      local t = w.type
      if t == "rect" then
        if w.border then R(x - 1, y - 1, ww + 2, hh + 2, color(w.border, 0xFF000000)) end
        R(x, y, ww, hh, color(w.color, 0x80000000))
      elseif t == "box" then
        if w.style == "raised" then panel(x, y, ww, hh, color(w.color, bg), th.light, th.dark, th.border)
        else bevel(x, y, ww, hh, th.slotDark, th.slotLight, color(w.color, th.slotBg)) end
      elseif t == "label" then
        local c = color(w.color, th.text)
        local ly = 0
        for para in (tostring(w.text or "") .. "\n"):gmatch("(.-)\n") do
          local lines = {}
          if w.w and w.w > 0 then
            local max, cur = math.max(1, math.floor(w.w / 6)), ""
            for word in para:gmatch("%S+") do
              if #cur == 0 then cur = word elseif #cur + 1 + #word <= max then cur = cur .. " " .. word else lines[#lines + 1] = cur; cur = word end
            end
            lines[#lines + 1] = cur
          else lines[1] = para end
          for _, line in ipairs(lines) do
            local lx = x
            if w.w and w.align == "center" then lx = x + math.floor((w.w - #line * 6) / 2)
            elseif w.w and w.align == "right" then lx = x + w.w - #line * 6 end
            T(lx, y + ly, line, c, w.scale)
            ly = ly + 10 * (w.scale or 1)
          end
        end
      elseif t == "button" then
        local text = clean(w.text or "")
        local bw2 = w.w or math.max(20, #text * 6 + 10 + (w.item and 18 or 0))
        local bh2 = w.h or 20
        local on = w.enabled ~= false
        panel(x, y, bw2, bh2, on and 0xFF6F6F6F or 0xFF3A3A3A, on and 0xFFA8A8A8 or 0xFF4A4A4A, on and 0xFF4A4A4A or 0xFF2A2A2A, 0xFF000000)
        local tx = x + math.floor((bw2 - #text * 6 - (w.item and 18 or 0)) / 2)
        if w.item then item(tx, y + math.floor((bh2 - 16) / 2), w.item, 1); tx = tx + 18 end
        T(tx, y + math.floor((bh2 - 8) / 2), text, on and 0xFFFFFFFF or 0xFFA0A0A0)
      elseif t == "textbox" then
        local bw2, bh2 = w.w or 80, w.h or 14
        if w.border ~= false then R(x, y, bw2, bh2, 0xFFA0A0A0); R(x + 1, y + 1, bw2 - 2, bh2 - 2, 0xFF000000) end
        local s = view.texts and view.texts[w.id] or w.text or ""
        if s == "" and w.placeholder then T(x + 4, y + math.floor((bh2 - 8) / 2), w.placeholder, 0xFF555555)
        else T(x + 4, y + math.floor((bh2 - 8) / 2), s:sub(-math.floor((bw2 - 8) / 6)), color(w.color, 0xFFE0E0E0)) end
      elseif t == "icon" then
        if w.frame then bevel(x - 1, y - 1, 18, 18, th.slotDark, th.slotLight, th.slotBg) end
        item(x, y, w.item or "minecraft:air", w.count or 1, w.countText)
      elseif t == "bar" then
        local bw2, bh2 = w.w or 100, w.h or 8
        local v = math.max(0, math.min(1, tonumber(w.value) or 0))
        bevel(x, y, bw2, bh2, th.slotDark, th.slotLight, color(w.bg, th.slotBg))
        local col = color(w.color, 0xFF4CAF50)
        if w.vertical then local fh = math.floor((bh2 - 2) * v + 0.5); R(x + 1, y + bh2 - 1 - fh, bw2 - 2, fh, col)
        else R(x + 1, y + 1, math.floor((bw2 - 2) * v + 0.5), bh2 - 2, col) end
        if w.text then T(x + math.floor((bw2 - #clean(w.text) * 6) / 2), y + math.floor((bh2 - 8) / 2), w.text, color(w.textColor, 0xFFFFFFFF)) end
      elseif t == "tabs" then
        local sel = (w == tabsW and view.tab) or w.selected or 1
        for i, r in ipairs(tabRects(w)) do
          local on = i == sel
          panel(r[1], r[2], r[3], r[4], on and color(w.color, bg) or color(w.offColor, th.tabOff), on and th.light or th.dark, th.dark, th.border)
          local tx, tt = r[1] + 5, w.tabs[i]
          if type(tt) == "table" and tt.item then item(tx, r[2] + math.floor((r[4] - 16) / 2), tt.item, 1); tx = tx + 18 end
          local s = tabText(tt)
          if #s > 0 then T(tx, r[2] + math.floor((r[4] - 8) / 2), s, on and th.text or th.dim) end
        end
      elseif t == "itemgrid" then
        local cols, rows = math.max(1, w.cols or 9), math.max(1, w.rows or 6)
        local gv = view.grids and w.id and view.grids[w.id]
        local items = gv and gv.items or {}
        for r = 0, rows - 1 do
          for c = 0, cols - 1 do
            local px, py = x + c * 18, y + r * 18
            if w.frame ~= false then bevel(px, py, 18, 18, th.slotDark, th.slotLight, th.slotBg) end
            local it = items[r * cols + c + 1]
            if it then
              if (it.count or 0) <= 0 then item(px + 1, py + 1, it.name, 1, it.craftable and "C" or nil)
              else item(px + 1, py + 1, it.name, it.count) end
            end
          end
        end
        if not gv then T(x + math.floor(cols * 9) - 21, y + rows * 9 - 4, "......", th.dim)
        elseif (gv.n or 0) == 0 then T(x + math.floor(cols * 9) - 24, y + rows * 9 - 4, "No items", th.dim) end
        if w.scrollbar ~= false then
          local bx, h = x + cols * 18 + 3, rows * 18
          bevel(bx, y, 12, h, th.slotDark, th.slotLight, th.slotBg)
          local total = gv and gv.rows or 0
          local max = math.max(0, total - rows)
          local thh = math.max(10, math.min(h - 2, max == 0 and h - 2 or math.floor((h - 2) * rows / (rows + max))))
          local ty = y + 1 + (max == 0 and 0 or math.floor((h - 2 - thh) * ((gv.scroll or 1) - 1) / max))
          panel(bx + 1, ty, 10, thh, max > 0 and (layout.theme == "dark" and 0xFF5A5D66 or 0xFFC6C6C6) or th.dark, th.light, th.dark, th.border)
        end
      elseif t == "crafting" then
        local items = view.slots and w.id and view.slots[w.id]
        for i = 0, 8 do
          local px, py = x + (i % 3) * 18, y + math.floor(i / 3) * 18
          bevel(px, py, 18, 18, th.slotDark, th.slotLight, th.slotBg)
          local it = items and items[i + 1]
          if it then item(px + 1, py + 1, it.name, it.count) end
        end
        R(x + 60, y + 25, 14, 4, th.dim)
        for i = 0, 6 do R(x + 74 + i, y + 21 + i, 1, 12 - 2 * i, th.dim) end
        bevel(x + 93, y + 18, 18, 18, th.slotDark, th.slotLight, th.slotBg)
        local res = items and items[10]
        if res then item(x + 94, y + 19, res.name, res.count) end
      elseif t == "slots" then
        local items = view.slots and w.id and view.slots[w.id]
        for i, p in ipairs(slotPositions(w)) do
          if w.frame ~= false then bevel(p[1], p[2], 18, 18, th.slotDark, th.slotLight, th.slotBg) end
          local it = items and items[i]
          if it then item(p[1] + 1, p[2] + 1, it.name, it.count) end
        end
      end
    end
  end
end

-- Draws one view filling the whole wall.
function M.draw(gpu, layout, view, opts)
  opts = opts or {}
  local pw, ph = gpu.getSize()
  gpu.fill(opts.bg or 0xFF000000)
  drawInto(gpu, layout, view, opts, 1, 1, pw, ph)
  pcall(gpu.sync)
end

-- Several players: split the wall into side-by-side (or 2x2) panes, each labelled with the player's name.
function M.drawSplit(gpu, layout, views, opts)
  opts = opts or {}
  local pw, ph = gpu.getSize()
  gpu.fill(opts.bg or 0xFF000000)
  local n = math.min(#views, 4)
  local cols = n <= 2 and n or 2
  local rows = math.ceil(n / cols)
  local cw, chh = math.floor(pw / cols), math.floor(ph / rows)
  local ts = math.max(1, math.floor(math.min(cw, chh) / 160))
  for i = 1, n do
    local v = views[i]
    local cx = 1 + ((i - 1) % cols) * cw
    local cy = 1 + math.floor((i - 1) / cols) * chh
    local lh = 10 * ts + 2
    if i > 1 then
      if (i - 1) % cols ~= 0 then pcall(gpu.filledRectangle, cx, cy, 1, chh, 0xFF404040) end
      if i > cols then pcall(gpu.filledRectangle, cx, cy, cw, 1, 0xFF404040) end
    end
    pcall(gpu.drawText, cx + 4, cy + 2, clean(v.player or "?"), 0xFFFFFF55, -1, ts, 1)
    drawInto(gpu, layout, v, opts, cx, cy + lh, cw, chh - lh)
  end
  pcall(gpu.sync)
end

-- Runs forever: redraws the wall whenever the layout, the shown player's tab/text or slot contents change.
function M.run(term, gpu, opts)
  opts = opts or {}
  if type(term) == "string" then term = peripheral.wrap(term) end
  if type(gpu) == "string" then gpu = peripheral.wrap(gpu) end
  term = term or peripheral.find("menu_terminal")
  gpu = gpu or peripheral.find("tm_gpu")
  assert(term, "menuwall: no menu_terminal"); assert(gpu, "menuwall: no tm_gpu")
  -- Tom's GPUs forget their resolution whenever the server restarts or the chunk reloads and drop back to
  -- 16 px per block, where only a small piece of the menu fits. Set it here, and again if it ever resets.
  local res = opts.res or 64
  local function checkRes()
    local w, _, _, _, size = gpu.getSize()
    if size == res and w > 0 then return false end
    pcall(gpu.refreshSize)      -- finds the monitors on the next server tick
    sleep(0.3)
    local ok, err = pcall(gpu.setSize, res)
    if not ok then print("menuwall: can't set resolution: " .. tostring(err)); res = size end
    return true
  end
  pcall(gpu.refreshSize)
  sleep(0.3)
  local layout, rev, lastSig = nil, -1, nil
  local slotEvery, n = math.max(1, math.floor(1 / (opts.interval or 0.25))), 0
  local cache = {}   -- per player: slots / grids
  while true do
    if checkRes() then lastSig = nil end
    local r = term.getRevision()
    if r ~= rev then layout, rev = term.getLayout(), r; cache = {}; n = 0 end
    local viewers = term.getViewers()
    local list = opts.player and { opts.player } or viewers
    if opts.split == false and #list > 1 then list = { list[1] } end
    if #list == 0 and opts.idle then
      if lastSig ~= "idle" then opts.idle(gpu, gpu.getSize()); pcall(gpu.sync); lastSig = "idle" end
    else
      if #list == 0 then list = { false } end
      local views, parts = {}, { rev }
      for idx, who in ipairs(list) do
        if idx > 4 then break end
        who = who or nil
        local c = cache[who or ""] or { slots = {}, grids = {} }
        cache[who or ""] = c
        local view = { player = who, tab = who and term.getTab(who) or nil, texts = {}, slots = c.slots, grids = c.grids }
        parts[#parts + 1] = tostring(who) .. ":" .. tostring(view.tab)
        for _, w in ipairs(widgets(layout)) do
          if w.id and w.type == "textbox" and who then view.texts[w.id] = term.getText(who, w.id); parts[#parts + 1] = tostring(view.texts[w.id]) end
        end
        if n % slotEvery == 0 then
          for _, w in ipairs(widgets(layout)) do
            if (w.type == "slots" or w.type == "crafting") and w.id then c.slots[w.id] = term.getSlots(w.id, who) end
          end
        end
        for _, w in ipairs(widgets(layout)) do
          if w.type == "crafting" and w.id then c.slots[w.id] = term.getSlots(w.id, who) end
          if w.type == "itemgrid" and w.id then c.grids[w.id] = who and term.getGridView(w.id, who) or nil end
        end
        parts[#parts + 1] = textutils.serialize(c.slots, { compact = true })
        parts[#parts + 1] = textutils.serialize(c.grids, { compact = true })
        views[#views + 1] = view
      end
      local sig = table.concat(parts, "|")
      if sig ~= lastSig then
        if #views > 1 then M.drawSplit(gpu, layout, views, opts) else M.draw(gpu, layout, views[1], opts) end
        lastSig = sig
      end
    end
    n = n + 1
    sleep(opts.interval or 0.25)
  end
end

return M
