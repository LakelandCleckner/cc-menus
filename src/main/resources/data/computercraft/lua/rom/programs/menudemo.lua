-- CC Menus demo: put a Menu Terminal next to (or on a wired modem with) this computer,
-- run "menudemo", then right-click the terminal.
local t = peripheral.find("menu_terminal") or error("No Menu Terminal found", 0)
local clicks = 0
-- Storage tab: reads an RS Bridge directly if one is attached, otherwise shows a few items fed from Lua
local bridge = peripheral.find("rs_bridge") or peripheral.find("rsBridge")
local bridgeName = bridge and peripheral.getName(bridge)
local sorts, sortN = { "count", "name", "mod" }, 1

-- Everything stays inside the 176 px panel. Allow 6 px per character: that is what the wall mirror uses, and the
-- game's own font is a little narrower. A tab is its text + 10 px (+ 18 with an icon) + 1 px gap, so four named
-- tabs only fit without icons.
local LINE = 26                                   -- characters that fit in a 160 px line
local function fit(s) return #s <= LINE and s or s:sub(1, LINE - 2) .. ".." end

t.setLayout{
  title = "CC Menus demo", width = 176, height = 172, theme = "dark",
  { type = "tabs", id = "tab", x = 0, y = -19, tabs = {
      { text = "Main" },
      { text = "Buffer", tooltip = "The terminal's own 27 slots" },
      { text = "Storage", tooltip = bridgeName and ("Live view of " .. bridgeName) or "Items fed from Lua" },
      { text = "Craft", tooltip = "Your own 3x3 grid. JEI + fills it from your inventory, then storage" } } },

  -- page 1
  { type = "label",   id = "hello", page = 1, x = 8, y = 18, text = "Hello from Lua!", color = colors.lime },
  { type = "button",  id = "count", page = 1, x = 8, y = 30, w = 70, h = 16, text = "Clicks: 0", tooltip = "Lua counts these" },
  { type = "textbox", id = "say",   page = 1, x = 84, y = 31, w = 84, placeholder = "Type here..." },
  { type = "label",   id = "echo",  page = 1, x = 8, y = 50, w = 160, text = "", color = colors.lightBlue },
  { type = "bar",     id = "clock", page = 1, x = 8, y = 60, w = 160, h = 8, value = 0, color = 0x3388FF },
  { type = "icon",    id = "gem",   page = 1, x = 8, y = 70, item = "minecraft:diamond", count = 64, frame = true },
  { type = "label",                 page = 1, x = 28, y = 75, text = "<- hover for item info" },

  -- page 2
  { type = "label",                 page = 2, x = 8, y = 18, text = "Shift-click to move items:" },
  { type = "slots",   id = "buf",   page = 2, source = "buffer", x = 7, y = 30, cols = 9, rows = 3 },

  -- page 3: storage grid (scroll, search, tooltips, R/U for JEI all happen on your PC)
  { type = "textbox", id = "search", page = 3, x = 92, y = 4, w = 76, h = 12, placeholder = "Search...", jei = true },
  { type = "itemgrid", id = "store", page = 3, x = 7, y = 18, cols = 8, rows = 3, source = bridgeName, search = "search", craftable = true },
  { type = "button",  id = "sort",  page = 3, x = 7, y = 74, w = 70, h = 13, text = "Sort: count" },

  -- page 4: crafting grid (each player has their own; refills from storage after crafting)
  { type = "crafting", id = "craft", page = 4, x = 29, y = 18 },
  { type = "label", page = 4, x = 8, y = 78, text = "Shift-click: craft a stack", color = colors.lightGray },

  -- always shown
  { type = "slots",   id = "inv",   source = "player", x = 7, y = 90 },
}

local function tick()
  local s = os.epoch("utc") / 1000
  t.update("clock", { value = (s % 10) / 10, text = textutils.formatTime(os.time(), true) })
end

if not bridgeName then
  t.setItems("store", {
    { name = "minecraft:diamond", count = 1234 }, { name = "minecraft:iron_ingot", count = 51200 },
    { name = "minecraft:oak_log", count = 64 }, { name = "minecraft:redstone", count = 2500000 },
    { name = "minecraft:ender_pearl", count = 0, isCraftable = true },
  })
end

local function main()
local timer = os.startTimer(0.5)
while true do
  local ev, a, b, c, d, e, f = os.pullEvent()
  if ev == "menu_button" and b == "count" then
    clicks = clicks + 1
    t.update("count", { text = "Clicks: " .. clicks })
  elseif ev == "menu_text" and b == "say" then
    t.update("echo", { text = fit(c .. ": " .. d) })
  elseif ev == "menu_submit" and b == "say" then
    t.update{ echo = { text = fit(c .. " sent: " .. d) }, say = { text = "" } }
  elseif ev == "menu_button" and b == "sort" then
    sortN = sortN % #sorts + 1
    t.update{ sort = { text = "Sort: " .. sorts[sortN] }, store = { sort = sorts[sortN] } }
  elseif ev == "menu_click" then          -- only for grids fed by setItems (no source)
    print(c .. " clicked " .. d.name .. " (" .. e .. ")")
  elseif ev == "menu_insert" then
    print(c .. " put " .. e .. " " .. f.name .. " in buffer slot " .. d)
  elseif ev == "menu_craft" then
    print(c .. " wants to craft " .. d.name)
  elseif ev == "menu_tab" then
    print(c .. " switched to tab " .. d)
  elseif ev == "menu_open" or ev == "menu_close" then
    print(ev, b)
  elseif ev == "timer" and a == timer then
    if #t.getViewers() > 0 then tick() end
    timer = os.startTimer(0.5)
  end
end
end

-- mirror the menu onto a Tom's Peripherals monitor wall if one is attached
local gpu = peripheral.find("tm_gpu")
if gpu then
  local menuwall = require("menuwall")
  parallel.waitForAny(main, function() menuwall.run(t, gpu) end)
else
  main()
end
