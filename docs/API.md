# CC Menus 1.6.0 (cc_menus) - Lua API

Needs: NeoForge 21.1, CC: Tweaked 1.113+. Install on **server and every client**.

Block: **Menu Terminal** (`cc_menus:menu_terminal`). Recipe: iron / glass pane / iron, iron / computer / iron, iron / chest / iron.
Attach it to a computer (touching it, or through a wired modem). Right-click it to open the menu the program set.
Peripheral type: `menu_terminal`. Built-in demo: run `menudemo` on any computer.

## Layout

```lua
t.setLayout{
  title = "Storage", width = 176, height = 166,   -- panel size in pixels
  theme = "vanilla" | "dark",  bg = 0x2B2D31,      -- optional panel colour
  showTitle = true, titleX = 8, titleY = 6, titleColor = ...,
  panel = true,                                     -- false = no background panel
  { type = ..., id = ..., x = ..., y = ..., ... },  -- widgets, drawn in order
}
```
Coordinates are pixels from the panel's top-left (negative is allowed, e.g. tabs above the panel).

**Keeping things inside the panel.** Nothing is clipped or shrunk for you. Budget 6 px per character (exact on the wall,
a safe upper bound in game, where the font averages about 5).
- Tab row: each tab is `chars * 6 + 10` px, `+ 18` with an icon, plus a 1 px gap. In a 176 px panel, four named tabs fit
  only without icons (Main/Buffer/Storage/Craft = 175). Icon-only tabs are 28 px each, so six fit (173).
- A `label` at x = 8 holds 26 characters (160 px). Without `w` it runs on past the edge; with `w` it wraps to another 10 px line,
  so cut names and other changing text in Lua.
- A 256x192 wall shows at most 256 px wide and 192 px tall, tabs included (tabs at y = -19 leave 173 for the panel).

Common widget fields: `id` (needed for events / update), `x`, `y`, `visible` (default true),
`page = n` (only shown while the first tabs widget has tab n selected; switching is instant, no Lua round trip),
`tooltip` (string or list of lines).

Colours: `0xRRGGBB`, `0xAARRGGBB`, `"#rrggbb"`, or a CC `colors.*` constant.

| type | fields |
|---|---|
| `label` | `text` (\n for new lines), `color`, `shadow`, `w` (wrap width), `align` left/center/right (needs w), `scale` |
| `button` | `text`, `w`, `h` (20), `item` (icon id), `enabled` |
| `textbox` | `w`, `h` (14), `text`, `placeholder`, `maxLength`, `border`, `color`, `jei` (true = shares JEI's search bar both ways) |
| `tabs` | `tabs = {"A", {text="B", item="minecraft:chest", tooltip="..."}}`, `selected` (1), `h` (18), `tabWidth`, `vertical`, `color`, `offColor` |
| `slots` | `source` = `"player"` (main + hotbar, 162x76), `"main"`, `"hotbar"`, `"armor"` (`cols=4` for a row), `"offhand"`, `"buffer"`, or a peripheral name (a chest etc. the computer can see); `cols`, `rows`, `from` (first slot, 1-based), `count`, `readonly`, `shiftTarget` (default true), `frame` (default true) |
| `icon` | `item`, `count`, `countText`, `frame` (hover shows the real item tooltip) |
| `bar` | `w`, `h`, `value` 0-1, `color`, `bg`, `text`, `textColor`, `vertical` |
| `itemgrid` | storage view, see below: `cols` (9), `rows` (6), `source`, `search`, `filter`, `sort`, `desc`, `craftable`, `readonly`, `shiftTarget`, `scrollbar`, `frame`, `emptyText`, `interval` |
| `crafting` | 3x3 crafting grid + result (120x54 px), each player has their own: `source` (storage for JEI fill / refill, default: first itemgrid with a source), `refill` (true: refill emptied slots from storage after a craft), `useBackpacks` (true) |
| `rect` | `w`, `h`, `color`, `border` |
| `box` | `w`, `h`, `style` = "inset" / "raised", `color` |

Real slots behave exactly like vanilla (shift-click, drag split, double-click, Mouse Tweaks).
Shift-click from player slots goes to the visible non-player slot groups (in layout order); from other groups it goes to the player.

Changing only non-slot things updates open screens in place. Adding/removing/moving `slots` widgets reopens the menu
(the mouse does not jump, but an item held on the cursor goes back to the inventory). To switch between sets of slots,
put all of them in the layout and use `page` / `visible`.

## Item grid (`itemgrid`)

A storage view like an RS / AE2 grid. Scrolling, searching, sorting and tooltips all run on the player's PC, so they are instant.
Tooltips are the real game tooltips (Apotheosis affixes, gems, enchant descriptions...) plus "Stored: n".

```lua
{ type = "textbox",  id = "search", x = 8, y = 4, w = 90, placeholder = "Search...", jei = true },
{ type = "itemgrid", id = "store",  x = 7, y = 18, cols = 9, rows = 6, source = "rs_bridge_0", search = "search", craftable = true },
```

- `source` = peripheral name of an **RS Bridge** or (since 1.2.0) an **ME Bridge** (reads the RS / AE2 network directly, every `interval` ticks, default 10 = 0.5 s),
  any **inventory** the computer can see (chest, drawer controller...), or `"buffer"`.
  With a source the mod moves items itself, like a real RS grid:
  left-click takes a stack, right-click half a stack, shift-click sends a stack to your inventory,
  clicking with an item on the cursor puts it in (right-click: one), shift-clicking items in your inventory puts them in storage.
  AE2: moving items costs the network power like an ME terminal does; with no power or channel the grid is empty and nothing moves.
  Grids nobody has on screen are not read; they catch up when their tab is opened.
- No `source`: Lua fills it with `setItems(id, list)` (e.g. `rs.getItems()` as is) and handles clicks itself (events below).
- `search` = id of a textbox that filters the grid as you type. Words must all match; `a|b` = either; `@mod`, `#tooltip text`, `$tag`, `-word` excludes.
  `filter` = a fixed extra filter Lua sets.
- `sort` = `"count"` (default, most first), `"name"`, `"mod"`, `"id"`; `desc` flips it. Change with `update("store", {sort = "name"})`.
  The order does not jump around while the mouse is over the grid.
- `craftable = true` also lists items the RS network can autocraft (shown with "Craft", or a blue dot if some are stored).
  Clicking one with 0 stored, or middle-clicking any craftable, sends `menu_craft` to Lua (RS has no "just craft" without Lua: call `rs.craftItem`).
- Mouse wheel scrolls (shift = a page), the scrollbar can be dragged. JEI: hover an item and press R / U.
- `readonly = true`: look but no taking/inserting. `shiftTarget = false`: shift-clicks from the inventory skip the grid.

Item tables Lua gets (events, `listGrid`): `{name, count, nbtHash, components, filter = {name, nbtHash}}`.
`filter` can go straight into `rs.exportItem(item.filter, ...)`.

## Crafting grid (`crafting`)

A real 3x3 crafting table inside the menu. Every player who has the menu open has their own grid (items go back to your inventory when you close it).
Shift-click the result to craft as many as fit in your inventory. JEI's "+" fills it: from your inventory first, then backpacks you carry
(inventory and all Curios slots), then storage (shift + "+" fills a stack per slot). After a craft, emptied slots refill from storage.
`getSlots(id [, player])` returns its 9 slots + result (slot 10). Multi-step jobs stay with the turtle crafter / RS autocrafting from Lua.

## Several players at once

Each player has their own tab, text boxes (so their own search), grid scroll and crafting grid. Every event says which player did it.
The buffer is shared. The wall mirror splits into side-by-side panes (2x2 for 3-4 players), each labelled with the player's name.

## Methods

| method | |
|---|---|
| `setLayout(t)` | replace the whole layout |
| `update(id, props)` | change fields of one widget, e.g. `update("bar", {value = 0.5})` |
| `update{ id1 = props, id2 = props }` | several at once (one network update) |
| `update(nil, props)` | top-level fields (title, width, ...) |
| `clear(id, key)` | remove a field |
| `setLayoutFor(player, t)` / `setLayoutFor({players}, t)` | (1.4.0+) a layout only for these players, until they close the menu; returns how many of them have it open. Others, and the next right-click, get the `setLayout` one. `update` also reaches these layouts. Check `t.setLayoutFor` exists first to support older jars |
| `getLayout([player])` | the current layout table (1.4.0+: of that player) |
| `getViewers()` | names of players who have it open |
| `open(player)` / `close([player])` | open for a player within 8 blocks / close for one or all |
| `getTab(player [, tabsId])`, `getText(player, id)` | that player's current tab / textbox text |
| `size()`, `list()`, `getItemDetail(slot)` | the terminal's 27-slot buffer |
| `pushItems(to, slot [, limit [, toSlot]])` / `pullItems(from, slot [, limit [, toSlot]])` | move between buffer and any inventory by peripheral name |
| `moveItems(from, to [, opts])`, `moveFluid(...)`, `moveChemical(...)` | (1.3.0+) straight from one block to another, see below |
| `listTanks(name)` | (1.3.0+) `{ {kind = "fluid"/"chemical", tank, name, amount, capacity}, ... }` of any block; `name` is missing on empty tanks |
| `listItems(name)` | (1.3.0+) `{ [slot] = {name, count} }` of any inventory or Mekanism machine |
| `givePlayer(player, slot [, count])` | buffer -> player inventory (within 8 blocks) |
| `giveCursor(player, slot [, count])` | buffer -> the item on that player's mouse cursor (they must have the menu open) |
| `setItems(id, items)` / `clearItems(id)` | items for a grid without `source` (only changes are sent) |
| `listGrid(id)` | everything in a grid (source or setItems), most first |
| `gridExtract(id, item [, count [, toSlot]])` | grid source -> buffer (item = `{name=, nbtHash=}`), returns amount |
| `gridInsert(id, slot [, count])` | buffer slot -> grid source, returns amount |
| `getGridView(id [, player])` | what that player sees now: `{scroll, rows, total, n, items = {{name, count, displayName, craftable}...}}` |
| `refresh([id])` | re-read grid sources now |
| `sourceType(name)` | (1.2.0+) what a `source` of that name is: `"rs"`, `"me"`, `"inventory"` or nil. Check `t.sourceType` exists first to support older jars |

**Moving things (1.3.0+).** `from` and `to` are peripheral names: an RS or ME Bridge (its whole storage), a Mekanism machine or any
valve / port / Logic Adapter of a multiblock, or any other inventory or tank; for items also `"buffer"`.
`opts = {name = "mekanism:fissile_fuel", amount = 1000}` (items: `count`, `nbtHash`), all optional. Returns how much moved, errors if an end
doesn't exist, isn't public or has no power. Mekanism blocks give outputs and take inputs only, whatever their side config says;
`hand = true` also empties inputs, as a player can. Needs Advanced Peripherals.
`t.moveChemical("me_bridge_0", "fissionReactorLogicAdapter_0", {name = "mekanism:fissile_fuel", amount = 1000})`

Setting `text` on a textbox or `selected` on tabs through `update` always overrides what the player has.
The buffer is also a normal inventory for other mods: the RS Bridge can `exportItem(filter, "<terminal name>")` into it.

## Events

All events: `event, terminalName, ...`

| event | args |
|---|---|
| `menu_open` / `menu_close` | player |
| `menu_button` | id, player, mouseButton (1), shiftHeld |
| `menu_tab` | id, player, tabIndex |
| `menu_text` | id, player, text (sent ~0.2 s after typing stops) |
| `menu_submit` | id, player, text (Enter) |
| `menu_click` | gridId, player, item, button ("left"/"right"/"middle"), shift (only grids without `source`) |
| `menu_insert` | gridId, player, bufferSlot, count, item (grids without `source`: the item is now in the buffer) |
| `menu_craft` | gridId, player, item, mouseButton, shift |

## Showing the menu on a Tom's Peripherals wall (display only)

`menuwall` is built in (`require("menuwall")`). It draws the terminal's layout on a `tm_gpu` wall and redraws only when
the layout, the shown player's tab / text boxes, or slot contents change. No touch or hover handling.

```lua
local menuwall = require("menuwall")
parallel.waitForAny(myProgram, function() menuwall.run(terminal, gpu, { player = nil, scale = nil, icons = "icons" }) end)
```
It draws at the biggest whole-number scale that fits (at least 1, `scale = n` to force one), mirrors item grids
(scroll position and search included), shows the first viewer's view (or `player`), uses the /tmicons icons in `icons/`, and `idle = function(gpu, w, h) ... end`
can draw a dashboard instead while nobody has the menu open. `menudemo` mirrors itself automatically if a tm_gpu is attached.

Extra methods used by it: `getRevision()` (goes up on each layout change), `getSlots(id [, player])` (items in a slots widget).

## Item data in setItems (1.4.1)

`setItems` keeps all item data (names of affixed gear, socketed gems, lore...). Before 1.4.1 any item with a list somewhere in its `components` came out completely plain, because Lua tables reach Java as maps. `keepsItemData()` only exists in jars that keep it: `if T.keepsItemData then ... end`. Data that still can't be read is left out alone and named once in the server log. Grids with a `source` never had this problem.

## Several storages as one (1.6.0)

A `source` (item grid, crafting grid, and the methods below) can name more than one storage: `source = "rs_bridge_0+me_bridge_0"`. They are read and used as one:

- The list has the sum of both. A chest that both reach (RS External Storage + AE2 Storage Bus, also the two halves of a double chest) is counted once. After such a chest changes AE2 can take up to 3 seconds to notice, so the number may be off for that long. Not recognised as the same: a controller block and the drawers behind it.
- Taking uses the smaller pile first and the other one for the rest. Storing goes where most of that item already is, an item neither has goes to the first name, and what doesn't fit goes to the other.
- A storage without power, or whose bridge is gone, is left out; the other one keeps working. Only what really moved is ever taken from a stack.
- `sourceType` returns `"merged"` for it.

`pick = true` on an itemgrid: clicks don't take anything, Lua gets `menu_pick` (terminal, grid id, player, item, "left"/"right"/"middle", shift). `pick = "middle"`: only for middle clicks. Middle-clicking an item with a pattern still sends `menu_craft`.

| Method | |
|---|---|
| `locate(source[, item])` | every disk, cell, storage block and outside inventory that has the item (`{name=, nbtHash=}`), or all of them without an item: `{ {source=, system="rs"/"me", kind="disk"/"block"/"external", x=, y=, z=, dimension=, block=, name=, slot=, disk=, diskName=, count=, used=, capacity=, unit="items"/"bytes", types=, maxTypes=, full=, shared=}, ... }`. With an item also `total` and `by = { [bridge] = count }`. Walks the whole network: call it when somebody asks, don't poll it |
| `extractFrom(source, item, count[, slot])`, `insertInto(source, slot[, count])` | like `gridExtract` / `gridInsert`, without a grid |
| `transfer(from, to, item, count)` | moves a stored item from one storage to another, returns the amount |
| `homeOf(source, items)` | for each item of a list the name of the storage it belongs in |
| `sharedItems(source)` | what adding up both lists would count twice |
| `storeInventory(source, player[, skip])` | a viewer's inventory without the hotbar into storage; `skip` = parts of item ids. Returns `{moved=, left=}` |
| `storeFrom(name, source)` | empties another inventory into storage. Returns `{moved=, left=}` |

All of these also take a single bridge or inventory name.
