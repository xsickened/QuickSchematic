# QuickSchematic – Fabric-Mod für Minecraft 26.3

Bereich auswählen → speichern → in Blickrichtung wieder einfügen. Ohne Litematica-Overhead: kein Wand-Item, kein Platzierungs-Overlay, kein Material-Abgleich. Dazu kommt der **Giant-Modus**, der jeden Block (oder jedes Item) als Riesenskulptur aus Blöcken baut, wobei jeder Texturpixel ein Block ist.

## Bauen

Voraussetzung: **JDK 25**.

```bash
./gradlew build
```

Die fertige Mod-Datei liegt danach in `build/libs/quickschematic-1.0.0.jar`. Kopiere sie zusammen mit der **Fabric API (0.169.0+26.3)** in deinen `mods`-Ordner (Fabric Loader ≥ 0.20.1).

Ohne lokales JDK geht es auch über GitHub: Projekt als Repository hochladen. Die mitgelieferte Action (`.github/workflows/build.yml`) baut dann automatisch, und die `.jar` liegt unter *Actions → Artifacts*.

## Tasten (Standard)

Alle Tasten lassen sich unter **Optionen → Steuerung → Tastenbelegung → QuickSchematic** ändern. Alternativ öffnet der Knopf „Tastenbelegung…“ im Mod-Menü diese Seite direkt.

| Taste | Funktion |
|---|---|
| **J** | Ecke 1 auf den angeschauten Block setzen (Reichweite 96 Blöcke) |
| **K** | Ecke 2 setzen |
| **I** | Auswahl speichern (Namen eingeben) |
| **B** | Auswahl in die Zwischenablage kopieren und direkt einfügen (ohne Namen) |
| **M** | Menü: Schematic wählen/löschen, Optionen |
| **V** | Einfügen bzw. Giant bauen. Ohne aktiven Modus öffnet V das Menü. |
| **R** | Vorschau um 90° drehen (im Farbverlauf: Richtung wechseln) |
| **O** | Vorschau festhalten / wieder dem Blick folgen lassen |
| **↑ ↓ ← →** | Vorschau vor/zurück/links/rechts schieben (relativ zur Blickrichtung). Ohne Vorschau wird die Auswahl verschoben. |
| **Bild↑ / Bild↓** | Vorschau bzw. Auswahl hoch/runter schieben |
| **H** | Farbverlauf-Einstellungen |
| **U** | 3D-Modell einfügen (Modell wählen, Größe, Optionen) |
| *(frei)* | 3D-Modell größer / kleiner – standardmäßig unbelegt, im Steuerungsmenü belegbar |
| **N** | Einfügen/Giant beenden bzw. Auswahl löschen |
| **G** | Giant-Modus an/aus |
| **Z** | Letztes Einfügen rückgängig machen (bis zu 10 Schritte) |

## So funktioniert's

**Speichern:** Mit J und K zwei Ecken anschauen und setzen. Die Auswahl erscheint als blaue Box. Dann I drücken und einen Namen eingeben. Gespeichert wird auch, in welche Richtung du dabei geschaut hast.

**Einfügen:** M drücken und eine Schematic anklicken. Sie erscheint dann **halbtransparent als Hologramm** an der Stelle, wo sie landen wird, mit grünem Rahmen. Jeder Block wird als durchscheinender Würfel in der Farbe seiner echten Textur gezeigt. Kleine Blöcke wie Fackeln oder Blumen erscheinen als kleinere Würfel. Ab ca. 4 Mio. Blöcken oder sehr vielen sichtbaren Flächen zeigt die Vorschau nur noch den Umriss, damit die FPS nicht einbrechen. Die Box folgt deinem Blick: Die nahe Kante liegt an dem Block, auf den du schaust, und das Gebäude erstreckt sich von dir weg, seitlich zentriert. Die Ausrichtung ist automatisch relativ zu deiner Blickrichtung, also so, wie du das Gebäude beim Speichern vor dir hattest. Mit R drehst du zusätzlich in 90°-Schritten, mit V setzt du es. Du kannst mehrfach hintereinander einfügen.

**Feinjustieren & Festhalten:** Mit O friert die Vorschau an ihrer Stelle ein. Du kannst dann herumlaufen und sie von allen Seiten prüfen. Mit den Pfeiltasten und Bild↑/↓ verschiebst du sie blockweise. Die Richtungen gelten relativ zu deiner Blickrichtung, und Verschieben hält die Vorschau automatisch fest. Im Giant-Modus mit Raster springt sie jeweils eine ganze Rasterzelle weiter. Ohne aktive Vorschau verschieben die Pfeiltasten die Auswahl selbst.

**Zwischenablage:** Auswahl setzen und B drücken. Die Auswahl landet ohne Namen und ohne Menü in deiner persönlichen Zwischenablage, und das Einfügen startet sofort. Mit V setzt du sie beliebig oft. Jeder Spieler hat seine eigene Zwischenablage, sie erscheint nicht in der Schematic-Liste.

**Farbverlauf:** Auswahl setzen und H drücken (oder im Menü „Farbverlauf…“). Dort stellst du ein:
- *Palette*: Alle, Wolle, Beton, Terrakotta, Buntglas, Stein & Erde, Holz, Kupfer, Natur & Nether. Die Zwischenstufen werden nur aus Blöcken dieser Palette gewählt.
- *Start/Ende*: mit den Pfeilen durchschalten oder „Aus Händen“ (Haupthand = Start, Nebenhand = Ende, beliebige Blöcke). Daneben gibt es einen Knopf zum Tauschen.
- *Richtung*: Blickrichtung, quer (links → rechts), unten → oben, diagonal, innen → außen.
- *Modus*: Auswahl komplett füllen oder nur vorhandene Blöcke umfärben (z.B. eine fertige Wand).
- *Übergang*: weich (Blöcke werden an den Grenzen gemischt, Dithering) oder harte Stufen.

Ein Farbstreifen zeigt sofort, wie der Verlauf aussieht und wie viele Blöcke er nutzt. „Vorschau anzeigen“ blendet ihn halbtransparent in die Welt ein. R wechselt dann die Richtung, die Pfeiltasten verschieben die Auswahl, O hält die Blickrichtung fest und V baut. Rückgängig mit Z funktioniert wie beim Einfügen. Max. ca. 2 Mio. Blöcke pro Verlauf.

**3D-Modelle:** Modelle in den Ordner `3d_modelle` im Spielordner legen, also `.minecraft/3d_modelle/`. Unterordner sind erlaubt, z.B. ein entpackter Download mit Texturordner. Der Knopf „Ordner öffnen“ im Modell-Fenster öffnet ihn direkt. Dann U drücken, Modell wählen und einstellen:
- *Höhe*: Zielhöhe in Blöcken (−10/−1/+1/+10, Klick auf die Anzeige springt durch 8/16/32/64/128/256). Breite und Tiefe ergeben sich aus den Proportionen. Das Fenster zeigt vorab die Endgröße und warnt, wenn sie zu groß wird (max. 512 pro Seite und ca. 2 Mio. Blöcke im umschließenden Quader).
- *Oben*: Y-Achse (Standard bei OBJ/glTF) oder Z-Achse (CAD-Programme, STL, 3D-Druck). Liegt ein Modell auf der Seite, hier umschalten.
- *Füllung*: Hohl (nur Oberfläche, deutlich weniger Blöcke) oder massiv. Bei massiv bekommt das Innere die Farbe der nächstgelegenen Oberfläche.
- *Blockpalette*: Standard (alle ~150 gleichmäßig gefärbten Vollblöcke) oder eine der Verlauf-Paletten (nur Wolle, nur Beton, nur Terrakotta …).

„Vorschau & platzieren“ zeigt das Modell halbtransparent in der Welt. Die Berechnung läuft im Hintergrund, und das HUD zeigt „Berechne Modell …“. Danach funktioniert alles wie beim Einfügen: R drehen, O festhalten, Pfeiltasten verschieben, V platzieren, Z rückgängig.

*Farben:* An jeder Stelle der Oberfläche wird die echte Texturfarbe gelesen (UV-Koordinaten), mit Material- und Vertexfarbe verrechnet und dem ähnlichsten Block der Palette zugeordnet. Pro Block entscheidet die Mehrheit der Abtastpunkte, damit an Farbkanten keine Mischfarben entstehen. Durchsichtige Texturstellen (z.B. Blätter) bleiben leer.

*Formate:*
- **OBJ** mit `.mtl` (Materialfarbe `Kd`, Textur `map_Kd`) und Vertexfarben.
- **glTF/GLB** mit eingebetteten oder externen Texturen, Basisfarbe und Knoten-Hierarchie.
- **STL** hat keine Farben und wird hellgrau gebaut.
- Texturen als PNG, JPG, BMP oder GIF. WebP, KTX2, TGA und DDS werden nicht gelesen, dann zählt nur die Materialfarbe.
- Draco-komprimierte glTF-Dateien sind nicht unterstützt.
- FBX, DAE oder 3DS vorher z.B. mit Blender als glTF exportieren.

**Giant-Modus:** G drücken und einen Block oder ein Item in die Hand nehmen (alternativ mit leerer Hand einen Block anschauen). Das Riesenmodell erscheint vorher ebenfalls halbtransparent, also genau so, wie es gebaut wird. V baut es dann.
- Volle Blöcke (Stein, Holz, Erz, Glas, Laub …) werden zum hohlen Würfel. Jede Seite bekommt ihre eigene Textur, also Oberseite, Seiten und Front (z.B. beim Ofen).
- Alles andere (Blumen, Fackeln, Türen, Werkzeuge, Essen …) wird zum flachen Pixelbild, das dich anschaut.
- Jeder Pixel wird dem farblich ähnlichsten von ca. 150 Baublöcken zugeordnet (Wolle, Beton, Terrakotta, Holz, Stein, Erzblöcke …). Verglichen wird im CIELAB-Farbraum, der wie das Auge sieht. Durchsichtige Pixel bleiben Luft.
- **Raster:** Alle Riesen rasten auf ein gemeinsames Gitter ein und liegen deshalb lückenlos nebeneinander und exakt übereinander, wie echte Blöcke in groß. Der erste Riese legt das Raster fest. Schaust du danach die Seite oder Oberseite eines Riesen an, landet der nächste genau daneben bzw. darauf. Im Menü lässt sich das Raster ausschalten („Giant-Raster“) oder an einer neuen Stelle beginnen („Raster neu setzen“). Das HUD zeigt Rastergröße und Ursprung.
- Die Texturen kommen aus dem aktiven Ressourcenpaket. Ein 32×-Paket ergibt also 32er-Riesen (max. 64). Gras und Laub werden in Ebenen-Biomfarbe eingefärbt.

**Optionen im Menü:**
- *Giant-Raster* / *Raster neu setzen*: siehe Giant-Modus.
- *Luft einfügen*: Bei AN werden Luftblöcke mitkopiert, das Ziel wird also „sauber“ überschrieben. Bei AUS bleibt vorhandenes Gelände stehen.

## Technisches

- Die Mod muss auf **Client und Server** installiert sein. Im Einzelspieler passiert das automatisch.
- Erlaubt nur im **Kreativmodus**, weil sie sonst ein Duplikator wäre.
- Schematics liegen als `.qschem` (GZIP-NBT) in `<Spielordner>/schematics/`. Im Einzelspieler ist das `.minecraft/schematics/`, auf einem Server der Serverordner.
- Kisteninhalte, Schilder und andere Block-Entity-Daten werden mitgespeichert. Entities (Tiere, Rahmen, Rüstungsständer) werden nicht kopiert.
- Großes Einfügen wird auf mehrere Ticks verteilt (60 000 Blöcke/Tick), damit der Server nicht hängt. Die maximale Auswahl beträgt 256 × 128 × 256.
- Blockzustände wie Treppen, Türen oder Zäune werden passend mitgedreht.

## Projektstruktur

```
src/main/java/de/quickschematic/        gemeinsamer Code (Server + Client)
  QuickSchematic.java     Mod-Einstieg, Paket-Handler, Rechteprüfung
  Placement.java          Ausrichtungs-/Rotationsmathematik (Vorschau = Ergebnis)
  Schematic.java          Format, Erfassen, Laden/Speichern
  SchematicStorage.java   Ordner, Liste, Namensprüfung
  PasteManager.java       Einfügen über mehrere Ticks + Rückgängig
  net/Payloads.java       Netzwerkpakete
src/client/java/de/quickschematic/client/
  QuickSchematicClient.java   Tasten, Tick-Logik, HUD
  SelectionRenderer.java      Boxen und Vorschau in der Welt
  GhostMesh.java              halbtransparentes Block-Hologramm (nur sichtbare Flächen)
  Raycast.java                Block-Raycast mit 96 Blöcken Reichweite
  GiantBuilder.java           Textur → Voxel-Riese, Blockfarben
  GradientTool.java           Farbverlauf aus Blockpaletten
  ColorMatcher.java           Farbe → ähnlichster Block einer Palette
  model/                      3D-Import: Mesh3D, ModelLoader (OBJ/glTF/STL), Voxelizer, ModelImport
  screen/                     Speichern-, Menü-, Verlauf- und Modell-Fenster
```
