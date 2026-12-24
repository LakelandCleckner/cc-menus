# CC Menus

Lets a ComputerCraft program open a real Minecraft menu. Not text on a monitor: an actual screen with item slots, a scrolling storage grid, buttons, tabs, text boxes and bars, described in a few lines of Lua.

Place a **Menu Terminal** next to a computer or on its cable, set a layout, and right-click the block.

## What you get

- **Real slots.** Shift-click, drag splitting, double-click and Mouse Tweaks work as in any chest.
- **Storage grids** that read Refined Storage, Applied Energistics 2 or any inventory. Scrolling, searching and sorting run on the player's own PC, with the game's real tooltips. Refined Storage and AE2 can even be used as one storage.
- **A 3x3 crafting grid** that JEI's + button fills from your inventory, your backpacks and storage.
- **Buttons, tabs, text boxes, labels, icons, bars and panels** that send events to your program.
- **Several players at once**, each with their own tab, search, scroll position and crafting grid.
- **Moving items, fluids and Mekanism chemicals** from one block to another by peripheral name.
- **A wall mirror**: the `menuwall` module draws the open menu on a Tom's Peripherals monitor wall.

## Requirements

| | |
|---|---|
| Minecraft | 1.21.1 |
| NeoForge | 21.1 or newer 21.1.x |
| CC: Tweaked | 1.113 or newer |
| Where | **server and every client** |

Optional, used when installed:

- **Advanced Peripherals** (made for 0.8.2a) for grids on an RS Bridge or ME Bridge, and for the move functions
- **Refined Storage 2** (made for 2.0.9) and/or **AE2** 19.2
- **Mekanism** 10.7 for moving items and chemicals in and out of its machines
- **JEI** for recipe filling and shared search
- **Curios** for backpacks worn in a Curios slot
- **Tom's Peripherals** for the wall mirror

## Getting started

Craft a Menu Terminal: iron, glass pane, iron / iron, computer, iron / iron, chest, iron. Put it against a computer and run `menudemo` for a tour, or start small:

```lua
local t = peripheral.find("menu_terminal")
t.setLayout {
  title = "Hello", width = 176, height = 100,
  { type = "label",  x = 8, y = 20, text = "Pick one:" },
  { type = "button", id = "yes", x = 8,  y = 36, w = 50, text = "Yes" },
  { type = "button", id = "no",  x = 64, y = 36, w = 50, text = "No" },
}
while true do
  local _, name, id, player = os.pullEvent("menu_button")
  print(player .. " clicked " .. id)
end
```

The full Lua reference, with every widget, method and event, is in [docs/API.md](docs/API.md).

Ready-made programs for storage, Mekanism, Ender IO, Ars Nouveau and more are in [cc-control-apps](https://github.com/LakelandCleckner/cc-control-apps).

## Building

You need Java 21 and an internet connection.

```
./gradlew build
```

On Windows use `gradlew.bat build`. The jar ends up in `build/libs/cc_menus-1.6.0.jar`.

## Status

The menus, grids and crafting are in use on a modded server. The newest parts (1.4.0 to 1.6.0: a layout per player, full item data in `setItems`, and Refined Storage and AE2 as one storage) were tested on a small test server and have seen little real play so far.

## Credits

Made by [LakelandCleckner](https://github.com/LakelandCleckner).

This add-on stands on the work of:

- [CC: Tweaked](https://modrinth.com/mod/cc-tweaked) by SquidDev and contributors, based on ComputerCraft by dan200
- [Advanced Peripherals](https://modrinth.com/mod/advancedperipherals) by Srendi (seniorendi), SirEdvin, zyxkad and contributors
- [Refined Storage](https://modrinth.com/mod/refined-storage) by raoulvdberge and the Refined Mods team
- [Applied Energistics 2](https://modrinth.com/mod/ae2) by the Applied Energistics team
- [Mekanism](https://modrinth.com/mod/mekanism) by the Mekanism team (aidancbrady, pupnewfster, thiakil and others)
- [Just Enough Items](https://modrinth.com/mod/jei) by mezz
- [Curios API](https://modrinth.com/mod/curios) by TheIllusiveC4
- [Tom's Peripherals](https://modrinth.com/mod/toms-peripherals) by tom5454
- [NeoForge](https://neoforged.net) by the NeoForged team

All of them belong to their authors. None of their code or files is included here, and this project is not affiliated with or endorsed by them.

## License

[MIT](LICENSE)
