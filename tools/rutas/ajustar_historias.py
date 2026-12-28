"""Ajusta una ruta ya armada (armar_rutas.py) con las historias revisadas a mano.

Uso: python3 ajustar_historias.py <carpeta de CBL-ReadingLists> <carpeta Guides>

- Cambia ruta-avengers.json: suma los números que faltan y ordena los tramos revisados.
- En ruta-marvel.json solo cambia el tipo de los cierres que pasan a ser esenciales.
- El orden sigue la historia (lo que pasa antes y después), no la fecha en que salió cada cómic.
- Escribe historias.json: qué papel cumple cada número (Prelude, Core, tie-ins, Red skies, Epilogue), por qué
  leerlo, cuándo, en cuántas listas del evento figura, y cómo pasar las posiciones viejas a las nuevas.
- Muestra dónde pone cada lista cada grupo (antes / durante / después), para revisar el orden.

Se corre una sola vez sobre las rutas recién armadas: si ya están ajustadas, avisa y no toca nada.
Los papeles y las frases los escribimos nosotros (sin spoilers); de las listas solo salen códigos y orden.
"""
import sys, re, html, json, os, glob

ROOT, OUT = sys.argv[1], sys.argv[2]
EV = "Marvel/Events/"
MG = "Marvel/Master Reading Order/Marvel Guides/2004-2012 Marvel Disassembled/"
MGP = MG + "Part 02 House of M/[Marvel] 2004-2012 "
CMRO = "Marvel/Master Reading Order/CMRO/Main/*.cbl"

LISTS = {
    "disassembled": {
        "CBRO": [EV + "CBRO/2002-2007 - Part 7/[Marvel] Avengers Disassembled (WEB-CBRO).cbl"],
        "LoCG": [EV + "LoCG/[2004] Avengers Disassembled (Marvel Comics)(LoCG).cbl"],
    },
    "secretwar": {},
    "houseofm": {
        "CBRO": [EV + "CBRO/2002-2007 - Part 7/[Marvel] House of M (WEB-CBRO).cbl"],
        "LoCG": [EV + "LoCG/[2005-2006] House of M (Marvel Comics)(LoCG).cbl"],
        "Marvel Guides": [MGP + "Part 2.1 House of M Prelude (MG).cbl", MGP + "Part 2.2 The World of M (MG).cbl",
                          MGP + "Part 2.3 The Fall of the House of M (MG).cbl"],
    },
    "civilwar": {
        "guía de Marvel": [EV + "Official/[Marvel] (2006-02) Civil War (Official).cbl"],
        "CBRO": [EV + "CBRO/2005-2009 - Part 8/[Marvel] Civil War (WEB-CBRO).cbl"],
        "LoCG": [EV + "LoCG/[2006-2007] Civil War (Marvel Comics)(LoCG).cbl"],
        "Marvel Guides": [MG + "Part 03 Road to Civil War/[Marvel] 2004-2012 Part 3.4 End of the Road (MG).cbl"]
                         + [MG + "Part 04 Civil War/[Marvel] 2004-2012 Part 4." + x + " (MG).cbl" for x in
                            ("1 Inciting Incident", "2 Unmasked", "3 All-Out War", "4 Casualties of War", "5 Epilogue")]
                         + [MG + "Part 06 Reconstruction/[Marvel] 2004-2012 Part 6.1 America's Legacy (MG).cbl"],
    },
    "worldwarhulk": {
        "CBRO": [EV + "CBRO/2005-2009 - Part 8/[Marvel] Planet Hulk (WEB-CBRO).cbl",
                 EV + "CBRO/2005-2009 - Part 8/[Marvel] World War Hulk (WEB-CBRO).cbl"],
        "LoCG": [EV + "LoCG/[2007-2008] World War Hulk (Marvel Comics)(LoCG).cbl"],
        "Marvel Guides": [MG + "Part 07 World War Hulk/[Marvel] 2004-2012 Part 7." + x + " (MG).cbl" for x in
                          ("1 Return of the World Breaker", "2 Weaponized Rage", "3 Aftersmash")],
    },
}
CORE = {"disassembled": [("Avengers", 1998, "500-503")], "secretwar": [("Secret War", 2004, "1-5")],
        "houseofm": [("House of M", 2005, "1-8")], "civilwar": [("Civil War", 2006, "1-7")],
        "worldwarhulk": [("World War Hulk", 2007, "1-5")]}

AV, NA, SSM, IM, TH, CF, CA = [("Avengers", 1998), ("New Avengers", 2004), ("Spectacular Spider-Man", 2003),
    ("Iron Man", 1998), ("Thor", 1998), ("Captain America & the Falcon", 2004), ("Captain America", 2002)]
FF, EX, FIN = ("Fantastic Four", 1998), ("Excalibur", 2004), ("Avengers Finale", 2005)
HM = ("House of M", 2005)
CW, FL, ASM, FF6 = ("Civil War", 2006), ("Civil War: Front Line", 2006), ("The Amazing Spider-Man", 1963), ("Fantastic Four", 1998)
WO, SH, XF, BP = ("Wolverine", 2003), ("She-Hulk", 2005), ("X-Factor", 2006), ("Black Panther", 2005)
H4H, SS, TB, PWJ = ("Heroes for Hire", 2006), ("The Sensational Spider-Man", 2006), ("Thunderbolts", 2006), ("Punisher War Journal", 2007)
WWH, WFL, HULK, ATI = ("World War Hulk", 2007), ("World War Hulk: Front Line", 2007), ("Incredible Hulk", 2000), ("Avengers: The Initiative", 2007)
MA = ("The Mighty Avengers", 2007)
CA5, IM4, MM, MK = ("Captain America", 2004), ("Iron Man", 2004), ("Ms. Marvel", 2006), ("Moon Knight", 2006)

# Cada grupo: papel, serie, números, por qué, cuándo, nota sobre el orden (opcional), tipo en la ruta (0 extra, 1 y 2 esencial).
STORIES = [
 {"id": "disassembled", "title": "Avengers Disassembled", "kind": "arc", "year": "2004",
  "about": "Un arco de cuatro números de Avengers, con tie-ins en otras series. Acá empieza la etapa moderna del equipo.",
  "groups": [
   ("prelude", AV, "72-76", "El #76 prepara cómo arranca el #500. Los anteriores llevan hasta ahí.", "Antes de Avengers #500", None, 1),
   ("redskies", SSM, "15-20", "Lleva el cartel de Disassembled, pero es una historia propia de Spider-Man.", "En cualquier momento antes de New Avengers #1", None, 0),
   ("prelude", IM, "84-85", "Muestra en qué anda Tony Stark justo antes.", "Antes de Avengers #500", None, 0),
   ("redskies", TH, "80-85", "Cuenta su propia saga, casi sin tocar la de los Avengers. Muy recomendada si te gusta Thor.", "Toda seguida, antes de Avengers #500",
    "CBRO la parte en dos y deja #82–85 para el final. Seguimos a CMRO y League of Comic Geeks, que la ponen entera antes.", 0),
   ("prelude", CF, "5-7", "Acerca a Captain America a lo que está por pasar en el equipo.", "Antes de Avengers #500", None, 0),
   ("prelude", CA, "29", "Empieza el último arco de esta serie, que sigue en el #30.", "Antes de Avengers #500", None, 0),
   ("core", AV, "500-503", "Es la historia en sí.", "Los cuatro seguidos", None, 1),
   ("complementary", EX, "8", "Qué pasa del lado de Genosha. Sirve si después vas a leer House of M.", "Después de Avengers #503",
    "Lo suma CBRO; League of Comic Geeks no lo incluye.", 0),
   ("complementary", IM, "86-89", "Lo que le toca vivir a Tony Stark por esos días.", "Después de Avengers #503 y antes de Avengers Finale",
    "League of Comic Geeks mezcla el #86 entre Avengers #500 y #501. Seguimos a CMRO y CBRO.", 0),
   ("epilogue", FIN, "1", "El cierre: la despedida de esta etapa del equipo.", "Después de Avengers #503 (y de Iron Man #89, si lo leés)",
    "CBRO lo deja al final de todos los cruces. Seguimos a CMRO, que lo pone justo después de Iron Man #89.", 1),
   ("complementary", CA, "30-32", "Termina el arco de Captain America que empezó en el #29.", "Después de Avengers Finale",
    "Las listas no coinciden: League of Comic Geeks los pone entre Avengers #502 y #503. Seguimos a CMRO.", 0),
   ("redskies", FF, "517-519", "Pasa después y es una aventura propia de los Fantastic Four.", "Después de Avengers Finale", None, 0),
  ]},
 {"id": "secretwar", "title": "Secret War", "kind": "event", "year": "2004–2005",
  "about": "Una miniserie de Nick Fury con varios héroes. Se cuenta sola, pero vuelve a importar más adelante.",
  "groups": [
   ("core", ("Secret War", 2004), "1-5", "Explica por qué cambia S.H.I.E.L.D. en New Avengers.", "Antes de New Avengers #1", 
    "Una lista de fans la pone entre New Avengers #3 y #4. Seguimos a CMRO y Marvel Guides.", 0),
   ("complementary", ("The Pulse", 2004), "6-9", "La misma historia vista por Jessica Jones y Luke Cage.", "Después de Secret War #5",
    "Marvel Guides pone el #6 entre Secret War #3 y #4. Seguimos a CMRO.", 0),
  ]},
 {"id": "houseofm", "title": "House of M", "kind": "event", "year": "2005",
  "about": "Un evento con miniserie propia de ocho números. Continúa lo que quedó abierto en Avengers Disassembled.",
  "groups": [
   ("prelude", EX, "13-14", "Lleva directo al comienzo de House of M.", "Antes de House of M #1", None, 0),
   ("core", HM, "1", "Es la historia en sí.", "Después de New Avengers #10", None, 2),
   ("complementary", ("The Uncanny X-Men", 1981), "462", "El evento visto por los X-Men de Uncanny.", "Después de House of M #1", None, 0),
   ("core", HM, "2-4", "Es la historia en sí.", "Después de House of M #1", None, 2),
   ("complementary", ("Mutopia X", 2005), "1-4", "Cómo es ese mundo para la policía de un barrio mutante.", "Entre House of M #4 y #5", None, 0),
   ("complementary", ("Spider-Man: House of M", 2005), "1-5", "La vida de Peter Parker en ese mundo.", "Entre House of M #4 y #5", None, 0),
   ("complementary", ("Incredible Hulk", 2000), "83-86", "Dónde está Hulk durante el evento.", "Entre House of M #4 y #5", None, 0),
   ("complementary", ("Black Panther", 2005), "7", "El evento visto desde Wakanda.", "Entre House of M #4 y #5", None, 0),
   ("complementary", ("Fantastic Four: House of M", 2005), "1-3", "Qué es de Doctor Doom en ese mundo.", "Entre House of M #4 y #5", None, 0),
   ("complementary", ("Iron Man: House of M", 2005), "1-3", "Qué es de Tony Stark en ese mundo.", "Entre House of M #4 y #5", None, 0),
   ("complementary", ("Wolverine", 2003), "33-35", "Cómo es la vida de Wolverine en ese mundo.", "Entre House of M #4 y #5", None, 0),
   ("redskies", ("Cable & Deadpool", 2004), "17", "Pasa por ese mundo, pero sigue su propia historia.", "Entre House of M #4 y #5", None, 0),
   ("complementary", ("New X-Men", 2004), "16-19", "Los alumnos de los X-Men en ese mundo.", "Entre House of M #4 y #5", None, 0),
   ("complementary", ("The Pulse", 2004), "10", "Se cruza con un personaje importante de la miniserie.", "Entre House of M #4 y #5", None, 0),
   ("redskies", ("The Pulse: House of M Special", 2005), "1", "Un diario inventado de ese mundo. Es una curiosidad, no hace avanzar la historia.", "Entre House of M #4 y #5", None, 0),
   ("complementary", ("The Uncanny X-Men", 1981), "463-465", "Sigue lo que empezó en el #462.", "Entre House of M #4 y #5", None, 0),
   ("redskies", ("Exiles", 2001), "69-71", "Los Exiles pasan por ese mundo dentro de su propia saga.", "Entre House of M #4 y #5", None, 0),
   ("redskies", ("New Thunderbolts", 2005), "11", "Usa ese mundo, pero sigue su propia historia.", "Entre House of M #4 y #5", None, 0),
   ("complementary", ("Captain America", 2004), "10", "Qué fue de Captain America en ese mundo. Se lee solo.", "Entre House of M #4 y #5", None, 0),
   ("complementary", ("House of M: Civil War", 2008), "1-5", "Cuenta el pasado de ese mundo.", "Entre House of M #4 y #5",
    "Se publicó en 2008, pero la historia pasa acá. CMRO lo deja para mucho después; CBRO y Marvel Guides lo ponen dentro del evento.", 0),
   ("complementary", ("House of M: Avengers", 2008), "1-5", "Muestra a otros héroes en ese mundo.", "Entre House of M #4 y #5",
    "Se publicó en 2008, pero la historia pasa acá. CMRO lo deja para mucho después; CBRO y Marvel Guides lo ponen dentro del evento.", 0),
   ("complementary", ("House of M: Masters of Evil", 2009), "1-4", "Sigue a los villanos en ese mundo.", "Entre House of M #4 y #5",
    "Se publicó en 2009, pero la historia pasa acá. CMRO lo deja para mucho después; CBRO y Marvel Guides lo ponen dentro del evento.", 0),
   ("core", HM, "5-8", "Es la historia en sí, hasta el final.", "Después de House of M #4", 
    "Las demás listas reparten los tie-ins entre los números de la miniserie. Seguimos a CMRO, que los junta entre el #4 y el #5: la historia se corta una sola vez.", 2),
   ("complementary", ("Giant-Size Ms. Marvel", 2006), "1", "Lo que el evento le deja a Ms. Marvel. Prepara su serie propia.", "Después de House of M #8", None, 0),
   ("epilogue", ("Decimation: House of M - The Day After", 2006), "1", "Cómo queda el mundo al día siguiente.", "Después de House of M #8", None, 1),
   ("complementary", ("Mutopia X", 2005), "5", "El final de Mutopia X, ya con el evento terminado.", "Después de House of M - The Day After", None, 0),
  ]},
 {"id": "civilwar", "title": "Civil War", "kind": "event", "year": "2006",
  "about": "Un evento con miniserie propia de siete números. Una ley obliga a los héroes a registrarse y los divide en dos bandos.",
  "groups": [
   ("prelude", ("The New Avengers: Illuminati", 2006), "1", "Una reunión secreta donde aparece el conflicto que va a dividir a todos.", "Antes de Civil War #1",
    "Algunas listas lo ponen después de Fantastic Four #536–537 y otras antes. Se entiende de las dos formas.", 0),
   ("prelude", FF6, "536-537", "Muestra de dónde sale algo que va a pesar mucho en Civil War.", "Antes de Civil War #1", None, 0),
   ("prelude", ASM, "529-531", "Cómo se acercan Spider-Man y Iron Man justo antes de que empiece todo.", "Antes de Civil War #1", None, 0),
   ("redskies", ("Civil War: Opening Shot Sketchbook", 2006), "1", "Bocetos y dibujos del evento. Es una curiosidad, no hace falta para la historia.", "Antes de Civil War #1", None, 0),
   ("core", CW, "1", "Es la historia en sí.", "Después de New Avengers Annual #1",
    "Cada lista reparte los tie-ins de otra manera entre los números de la miniserie. Seguimos a CMRO y juntamos los de cada serie, para cortar menos la historia.", 2),
   ("complementary", WO, "42", "Wolverine sale a buscar al responsable de lo que pasa en Civil War #1.", "Entre Civil War #1 y #2", None, 0),
   ("complementary", SH, "8", "El conflicto visto desde el lado de la ley.", "Entre Civil War #1 y #2", None, 0),
   ("complementary", FL, "1", "El evento contado por dos periodistas y por la gente que queda en el medio.", "Entre Civil War #1 y #2", None, 0),
   ("complementary", XF, "8", "Qué piensan en X-Factor de lo que está pasando.", "Entre Civil War #1 y #2", None, 0),
   ("essential", NA, "21", "Dónde queda parado Captain America. Durante el evento, New Avengers sigue a un integrante por número.", "Entre Civil War #1 y #2", None, 1),
   ("essential", ASM, "532", "La decisión que lleva a Spider-Man al final de Civil War #2.", "Entre Civil War #1 y #2", None, 1),
   ("core", CW, "2", "Es la historia en sí.", "Después de The Amazing Spider-Man #532", None, 2),
   ("essential", ASM, "533", "Lo que cambia para Spider-Man apenas termina Civil War #2.", "Entre Civil War #2 y #3", None, 1),
   ("complementary", FL, "2-3", "Sigue a los periodistas y a la gente que queda en el medio.", "Entre Civil War #2 y #3", None, 0),
   ("complementary", SH, "9", "Cómo le pega el conflicto a la vida de She-Hulk.", "Entre Civil War #2 y #3", None, 0),
   ("complementary", TB, "103-105", "Qué lugar ocupan los Thunderbolts en el conflicto.", "Entre Civil War #2 y #3", None, 0),
   ("redskies", TB, "106-108", "Sigue la historia propia de los Thunderbolts y casi no toca Civil War.", "Entre Civil War #2 y #3",
    "No figura en las listas de League of Comic Geeks ni de Marvel. Va acá porque continúa los #103–105.", 0),
   ("complementary", H4H, "1", "Un grupo de héroes a sueldo toma partido.", "Entre Civil War #2 y #3", None, 0),
   ("essential", NA, "22-23", "Qué eligen Luke Cage y Spider-Woman. Cambia cómo queda el equipo.", "Entre Civil War #2 y #3", None, 1),
   ("complementary", SS, "28-31", "Lo que cambió para Spider-Man, visto por la gente que lo rodea.", "Entre Civil War #2 y #3", None, 0),
   ("complementary", ("Civil War: Young Avengers & Runaways", 2006), "1-4", "Los héroes más jóvenes quedan atrapados en el conflicto.", "Entre Civil War #2 y #3",
    "Cada lista lo pone en un lugar distinto. Seguimos a CMRO y Marvel Guides, que lo dejan junto.", 0),
   ("complementary", FF6, "538", "Adentro de los Fantastic Four no todos piensan igual.", "Entre Civil War #2 y #3", None, 0),
   ("complementary", BP, "18", "El evento visto por Black Panther y Storm.", "Entre Civil War #2 y #3", None, 0),
   ("complementary", ("Civil War: Choosing Sides", 2006), "1", "Historias cortas de personajes que eligen de qué lado están.", "Entre Civil War #2 y #3", None, 0),
   ("core", CW, "3-4", "Es la historia en sí.", "Después de Civil War #2", None, 2),
   ("complementary", XF, "9", "X-Factor decide qué hacer con el conflicto.", "Entre Civil War #4 y #5", None, 0),
   ("redskies", ("New X-Men", 2004), "28-31", "Sigue la historia propia de los alumnos de los X-Men y casi no toca Civil War.", "Entre Civil War #4 y #5", None, 0),
   ("complementary", FL, "4-7", "La investigación de los periodistas se complica.", "Entre Civil War #4 y #5", None, 0),
   ("complementary", H4H, "2-3", "El grupo de héroes a sueldo sigue a la gente de Captain America.", "Entre Civil War #4 y #5", None, 0),
   ("complementary", ("Cable & Deadpool", 2004), "30-32", "Cable y Deadpool no ven el conflicto de la misma manera.", "Entre Civil War #4 y #5", None, 0),
   ("redskies", ("Civil War Files", 2006), "1", "Fichas de personajes escritas como si fueran de Iron Man. Es una curiosidad, no hace falta para la historia.", "Entre Civil War #4 y #5", None, 0),
   ("complementary", WO, "43-48", "Cómo sigue la búsqueda que empezó en Wolverine #42.", "Entre Civil War #4 y #5",
    "Las listas lo reparten a lo largo de todo el evento. Seguimos a CMRO, que lo junta entre el #4 y el #5.", 0),
   ("complementary", CA5, "22-24", "El conflicto visto por la gente más cercana a Captain America. Prepara Captain America #25.", "Entre Civil War #4 y #5", None, 0),
   ("complementary", BP, "19-23", "Black Panther y Storm viajan para ver el conflicto de cerca.", "Entre Civil War #4 y #5", None, 0),
   ("complementary", ("Civil War: X-Men", 2006), "1-4", "Por qué los X-Men no pueden quedarse afuera del todo.", "Entre Civil War #4 y #5", None, 0),
   ("complementary", MM, "6-8", "El evento desde el lado de los que apoyan el registro.", "Entre Civil War #4 y #5", None, 0),
   ("redskies", MM, "9-10", "Sigue la historia propia de Ms. Marvel y casi no toca Civil War.", "Entre Civil War #4 y #5", None, 0),
   ("redskies", ("Daily Bugle Civil War Newspaper Special", 2006), "1", "Un diario inventado sobre el evento. Es una curiosidad, no hace falta para la historia.", "Entre Civil War #4 y #5", None, 0),
   ("essential", NA, "24", "Qué hace Sentry con el conflicto.", "Entre Civil War #4 y #5", None, 1),
   ("complementary", ("Civil War: The Return", 2007), "1", "Vuelve un personaje importante. Se lee solo y prepara historias de más adelante.", "Entre Civil War #4 y #5",
    "CBRO, League of Comic Geeks y Marvel lo ponen más cerca del final. Seguimos a CMRO y Marvel Guides.", 0),
   ("complementary", ("Iron Man/Captain America: Casualties of War", 2007), "1", "Iron Man y Captain America hablan cara a cara. Ayuda a entender a los dos.", "Entre Civil War #4 y #5",
    "Las listas no coinciden: algunas lo ponen justo antes del final. Seguimos a CMRO y Marvel Guides.", 0),
   ("complementary", FF6, "539-540", "Cómo sigue el conflicto adentro de los Fantastic Four.", "Entre Civil War #4 y #5", None, 0),
   ("essential", ASM, "534-535", "Qué piensa Spider-Man a medida que el conflicto crece. Lleva directo a Civil War #5.", "Entre Civil War #4 y #5", None, 1),
   ("core", CW, "5", "Es la historia en sí.", "Después de The Amazing Spider-Man #535", None, 2),
   ("essential", ASM, "536-537", "Qué pasa con Spider-Man a partir de Civil War #5.", "Entre Civil War #5 y #6",
    "CMRO y League of Comic Geeks ponen el #537 más tarde. Lo juntamos con el #536, como CBRO y Marvel Guides, porque pasa antes del final.", 1),
   ("complementary", PWJ, "1", "Cómo se mete Punisher en el conflicto.", "Entre Civil War #5 y #6", None, 0),
   ("complementary", FF6, "541-542", "Qué hace cada integrante de los Fantastic Four.", "Entre Civil War #5 y #6", None, 0),
   ("complementary", FL, "8-9", "Los periodistas encuentran algo más grande de lo que esperaban.", "Entre Civil War #5 y #6", None, 0),
   ("complementary", ("Civil War: War Crimes", 2007), "1", "Kingpin trata de sacar ventaja del conflicto. Se lee solo.", "Entre Civil War #5 y #6", None, 0),
   ("complementary", IM4, "13-14", "El conflicto desde el lado de Tony Stark.", "Entre Civil War #5 y #6",
    "Algunas listas ponen el #13 antes de Civil War #3. Seguimos a CMRO, que junta los dos.", 0),
   ("redskies", ("Blade", 2006), "5", "Blade y Wolverine se cruzan en una historia aparte.", "Entre Civil War #5 y #6", None, 0),
   ("redskies", MK, "7-12", "Es una historia propia de Moon Knight. El conflicto aparece de fondo.", "Entre Civil War #5 y #6",
    "CMRO lo pone después del #2. Seguimos a CBRO y Marvel Guides, que no lo cortan.", 0),
   ("complementary", SS, "32-34", "Peter y Mary Jane tratan de vivir con lo que cambió.", "Entre Civil War #5 y #6", None, 0),
   ("complementary", ("Winter Soldier:  Winter Kills", 2007), "1", "Una Navidad de Winter Soldier en medio del conflicto. Se lee solo.", "Entre Civil War #5 y #6", None, 0),
   ("essential", NA, "25", "Qué hace Iron Man cuando el conflicto llega a su propia casa.", "Entre Civil War #5 y #6", None, 1),
   ("core", CW, "6-7", "Es la historia en sí, hasta el final.", "Después de New Avengers #25", None, 2),
   ("complementary", PWJ, "2-4", "Qué hizo Punisher en los últimos números del evento, y lo que siguió.", "Después de Civil War #7", None, 0),
   ("complementary", BP, "24-25", "El final del evento visto por Black Panther y Storm.", "Después de Civil War #7", None, 0),
   ("complementary", FL, "10-11", "Cómo termina la investigación de los periodistas.", "Después de Civil War #7",
    "Algunas listas ponen el #10 antes de Civil War #7. Seguimos a CMRO, que los deja juntos.", 0),
   ("complementary", ASM, "538", "Lo que el evento le deja a Spider-Man. Empieza su próxima historia.", "Después de Civil War #7", None, 0),
   ("complementary", FF6, "543", "Cómo quedan los Fantastic Four.", "Después de Civil War #7", None, 0),
   ("epilogue", CA5, "25", "Lo que pasa con Captain America después del evento. Es uno de los números más importantes de la época.", "Después de Civil War #7", None, 1),
   ("complementary", PWJ, "5", "Cómo sigue Punisher después de Captain America #25.", "Después de Captain America #25", None, 0),
   ("epilogue", ("Civil War: The Confession", 2007), "1", "Lo que quedó sin decirse. Cierra el evento.", "Después de Captain America #25", None, 1),
   ("epilogue", ("Civil War: The Initiative", 2007), "1", "Cómo queda organizado el mundo de los héroes. Da paso a lo que sigue.", "Después de Civil War: The Confession",
    "League of Comic Geeks y Marvel lo ponen antes de Captain America #25. Seguimos a CBRO y Marvel Guides.", 1),
   ("epilogue", ("Fallen Son: The Death of Captain America", 2007), "1-5", "Cómo recibe cada héroe lo que pasó en Captain America #25.", "Después de Captain America #25", None, 1),
   ("redskies", ("Civil War: Battle Damage Report", 2007), "1", "Un informe con datos del evento. Es una curiosidad, no hace falta para la historia.", "Después de Civil War #7", None, 0),
  ]},
 {"id": "worldwarhulk", "title": "World War Hulk", "kind": "event", "year": "2007",
  "about": "Un evento con miniserie propia de cinco números. Hulk vuelve a la Tierra a buscar a los que lo mandaron lejos.",
  "groups": [
   ("prelude", HULK, "92-105", "Planet Hulk: dónde estuvo Hulk todo este tiempo y por qué vuelve enojado. Es una de sus historias más queridas.", "Antes de World War Hulk #1",
    "Pasa al mismo tiempo que Civil War, lejos de la Tierra. CMRO y Continuity Guide lo ponen antes. Lo dejamos acá para que se lea de corrido con lo que sigue.", 0),
   ("essential", HULK, "106", "Qué pasa en la Tierra justo antes de que llegue Hulk.", "Antes de World War Hulk #1", None, 1),
   ("prelude", ("World War Hulk Prologue: World Breaker", 2007), "1", "Hulk, camino a la Tierra. Si no leíste Planet Hulk, te pone al día.", "Antes de World War Hulk #1", None, 1),
   ("core", WWH, "1", "Es la historia en sí.", "Después de World War Hulk Prologue: World Breaker", None, 2),
   ("complementary", IM4, "19", "La llegada de Hulk, vista desde el lado de Tony Stark.", "Entre World War Hulk #1 y #2", None, 0),
   ("complementary", ("World War Hulk: X-Men", 2007), "1-3", "Hulk tiene una pregunta para el profesor Xavier.", "Entre World War Hulk #1 y #2", None, 0),
   ("complementary", ("World War Hulk: Gamma Corps", 2007), "1-4", "Un grupo con cuentas pendientes con Hulk sale a buscarlo.", "Entre World War Hulk #1 y #2", None, 0),
   ("complementary", WFL, "1", "El evento contado por los periodistas y la gente de la ciudad.", "Entre World War Hulk #1 y #2", None, 0),
   ("complementary", ("Ghost Rider", 2006), "12-13", "Ghost Rider se cruza en el camino de Hulk.", "Entre World War Hulk #1 y #2", None, 0),
   ("complementary", H4H, "11-15", "El grupo de héroes a sueldo queda metido en el conflicto. Es el final de su serie.", "Entre World War Hulk #1 y #2",
    "CBRO y Marvel Guides ponen los #14–15 después de World War Hulk #3. Seguimos a CMRO, que la deja junta.", 0),
   ("redskies", ("The Irredeemable Ant-Man", 2006), "10", "Ant-Man anda en lo suyo mientras Hulk ataca. Casi no toca el evento.", "Entre World War Hulk #1 y #2", None, 0),
   ("core", WWH, "2", "Es la historia en sí.", "Después de World War Hulk #1", None, 2),
   ("essential", HULK, "107-108", "La otra mitad de la historia: los que creen que Hulk tiene razón.", "Entre World War Hulk #2 y #3", None, 1),
   ("complementary", ATI, "4", "Los héroes nuevos de The Initiative enfrentan su primera crisis grande.", "Entre World War Hulk #2 y #3", None, 0),
   ("complementary", WFL, "2-3", "Cómo sigue la vida en la ciudad con Hulk al mando.", "Entre World War Hulk #2 y #3", None, 0),
   ("complementary", PWJ, "12", "Punisher cuida la ciudad a su manera. Se lee solo.", "Entre World War Hulk #2 y #3",
    "Marvel Guides y Continuity Guide lo ponen después del #4. Seguimos a CMRO y CBRO.", 0),
   ("core", WWH, "3", "Es la historia en sí.", "Después de World War Hulk #2", None, 2),
   ("complementary", IM4, "20", "Qué hace S.H.I.E.L.D. mientras tanto.", "Entre World War Hulk #3 y #4",
    "Cada lista lo pone en un lugar distinto. Seguimos a CMRO.", 0),
   ("complementary", ATI, "5", "Sigue la misión que empezó en Avengers: The Initiative #4.", "Entre World War Hulk #3 y #4", None, 0),
   ("essential", HULK, "109-110", "Amadeus Cho y sus aliados quieren frenar esto sin pelear.", "Entre World War Hulk #3 y #4", None, 1),
   ("core", WWH, "4", "Es la historia en sí.", "Después de World War Hulk #3", None, 2),
   ("complementary", WFL, "4-5", "Los periodistas siguen un caso adentro del territorio de Hulk.", "Entre World War Hulk #4 y #5", None, 0),
   ("core", WWH, "5", "Es la historia en sí, hasta el final.", "Después de World War Hulk #4", None, 2),
   ("essential", HULK, "111", "El final visto por Amadeus Cho y sus aliados.", "Después de World War Hulk #5", None, 1),
   ("complementary", WFL, "6", "Cómo termina la investigación de los periodistas.", "Después de World War Hulk #5", None, 0),
   ("epilogue", ("World War Hulk: Aftersmash", 2008), "1", "Cómo queda la ciudad y qué pasa con los que llegaron con Hulk.", "Después de World War Hulk #5", None, 1),
   ("complementary", ("World War Hulk Aftersmash: Damage Control", 2008), "1-3", "La empresa que limpia después de las peleas. Tiene mucho humor.", "Después de World War Hulk: Aftersmash", None, 0),
   ("complementary", ("World War Hulk Aftersmash: Warbound", 2008), "1-5", "Qué hacen los compañeros de Hulk en la Tierra.", "Después de World War Hulk: Aftersmash", None, 0),
   ("complementary", HULK, "112", "Cómo siguen Hercules y Amadeus Cho. Desde acá la serie pasa a ser de ellos.", "Después de World War Hulk: Aftersmash", None, 0),
   ("complementary", ("Incredible Hercules", 2008), "113-115", "Hercules y Amadeus Cho, después de World War Hulk. Continúa Incredible Hulk #112.", "Después de Incredible Hulk #112", None, 0),
  ]},
]

def rng(t):
    a, _, b = t.partition("-")
    return [str(n) for n in range(int(a), int(b or a) + 1)]

def load(path):
    t = open(path, encoding="utf-8", errors="replace").read()
    out = []
    for a, b in re.findall(r"<Book ([^>]*)>\s*(<Database[^>]*>)", t):
        d = dict(re.findall(r'(\w+)="([^"]*)"', a)); m = re.search(r'Name="cv"[^>]*Issue="(\d+)"', b)
        if m: out.append((html.unescape(d["Series"]), int(d.get("Volume") or 0), d["Number"], int(m.group(1))))
    return out

cmro = [x for p in sorted(glob.glob(os.path.join(ROOT, glob.escape("Marvel/Master Reading Order/CMRO/Main") + "/*.cbl"))) for x in load(p)]
lists = {s: {n: [x for p in ps for x in load(os.path.join(ROOT, p))] for n, ps in l.items()} for s, l in LISTS.items()}
# Código de Comic Vine de cada (serie, volumen, número), de todas las listas juntas.
ID = {}
for l in [cmro] + [x for s in lists.values() for x in s.values()]:
    for n, v, k, i in l:
        ID.setdefault((n, v, k), set()).add(i)
KNOWN = {x[0] for n in ("avengers", "marvel") for x in json.load(open(os.path.join(OUT, f"ruta-{n}.json")))["items"]}
def ids(s, t):
    # Si las listas traen dos códigos para el mismo número, vale el que ya está en las rutas.
    out = [x if len(x) == 1 else x & KNOWN for x in (ID[(s[0], s[1], k)] for k in rng(t))]
    assert all(len(x) == 1 for x in out), (s, t, out)
    return [min(x) for x in out]

# MARK: ruta de Avengers
path = os.path.join(OUT, "ruta-avengers.json")
r = json.load(open(path))
if "rev" in r: sys.exit("ruta-avengers.json ya está ajustada: volvé a armarla con armar_rutas.py primero.")
final = r["items"]; S = [tuple(s) for s in r["series"]]
def sidx(s):
    if s not in S: S.append(s)
    return S.index(s)
name = lambda x: tuple(S[x[1]])
for x in final: ID.setdefault((*name(x), x[2]), {x[0]})  # lo que está en la ruta y en ninguna lista comparada
def items(s, t, kind): return [[i, sidx(s), k, kind] for i, k in zip(ids(s, t), rng(t))]
def groups(story, a=0, b=None):
    g = next(x for x in STORIES if x["id"] == story)["groups"][a:b]
    return [it for role, s, t, why, when, note, kind in g for it in items(s, t, kind)]
def kept(s, t):
    row = {x[0]: x for x in final}
    return [row[i] for i in ids(s, t)]
def at(s, k): return next(i for i, x in enumerate(final) if x[0] == ids(s, k)[0])

# Un paso por versión publicada: para pasar un punto de partida guardado, las apps aplican los pasos que faltan.
# Los pasos ya publicados no se tocan (si no, se corren los puntos de partida); lo nuevo va en un paso más.
steps = []
def step(first, last, new):
    """Cambia el tramo de la ruta [first, last] por los números de `new`, sin perder ninguno."""
    global final
    old, done = final, {x[0] for x in new}
    assert len(done) == len(new), "números repetidos en el tramo"
    lost = [x for x in old[first:last + 1] if x[0] not in done]
    assert not lost, ("se perderían", [(name(x), x[2]) for x in lost])
    dup = [x for x in old[:first] + old[last + 1:] if x[0] in done]
    assert not dup, ("ya estaban en otro lado", [(name(x), x[2]) for x in dup])
    final = old[:first] + new + old[last + 1:]
    pos = {x[0]: i for i, x in enumerate(final)}
    assert len(pos) == len(final) and {x[0] for x in old} <= set(pos)
    runs = []
    for i, x in enumerate(old):
        if not runs or pos[x[0]] - runs[-1][1] != i - runs[-1][0]: runs.append([i, pos[x[0]]])
    for s in r["stages"] + r["marks"]: s["i"] = pos[old[s["i"]][0]]
    steps.append(runs)
    print("Avengers:", len(old), "→", len(final), "· posiciones:", runs)

# Paso 1 (0.62 / Android 0.16): Avengers Disassembled → House of M.
first, last = at(AV, "56") + 1, at(NA, "20")
gla = [x for x in final[first:last] if name(x)[0] == "G.L.A."]
glx = [x for x in final[first:last] if name(x)[0] == "GLX-Mas Special"]
step(first, last, items(AV, "57-64", 1) + kept(AV, "65-71") + groups("disassembled", 0, 1) + items(AV, "77-84", 1)
     + groups("disassembled", 1) + gla + groups("secretwar") + kept(NA, "1-10")
     + groups("houseofm") + kept(NA, "11-15") + glx + kept(NA, "16-20"))
r["marks"] += [{"i": at(AV, "500"), "t": "Avengers Disassembled (2004)", "k": "s"},
               {"i": at(HM, "1"), "t": "House of M (2005)", "k": "e"}]

# Paso 2 (0.63 / Android 0.17): Civil War.
cw = groups("civilwar")
def before(s, k): return next(i for i, x in enumerate(cw) if x[0] == ids(s, k)[0])
a, b = before(FF6, "543"), before(("Fallen Son: The Death of Captain America", 2007), "1")
step(at(ASM, "529"), at(NA, "26"), cw[:a] + kept(ASM, "539") + cw[a:b] + kept(NA, "26") + cw[b:]
     + kept(("Deadpool/GLI Summer Fun Spectacular", 2007), "1"))

# Paso 3 (0.64 / Android 0.18): World War Hulk. CMRO, Marvel Guides y Continuity Guide ponen antes
# New Avengers #27–37 y The Mighty Avengers #1–11; Illuminati y el prólogo quedan pegados a Secret Invasion.
ILL, FF, NAA = ("New Avengers: Illuminati", 2007), FF6, ("New Avengers Annual", 2006)
step(at(MM, "13"), at(MA, "11"),
     kept(MM, "13-17") + kept(TB, "112-115") + kept(("Omega Flight", 2007), "1-5") + kept(MK, "13") + kept(CA5, "26-30")
     + kept(NA, "27-32") + kept(("New Warriors", 2007), "1-8") + kept(BP, "26") + kept(FF, "544-546") + kept(BP, "27-30")
     + kept(FF, "547-550") + kept(PWJ, "6-11") + kept(MA, "1-6") + kept(("Sub-Mariner", 2007), "1-6")
     + kept(("Penance: Relentless", 2007), "1-5") + kept(NA, "33") + kept(MA, "7") + kept(NA, "34") + kept(MA, "8")
     + kept(NA, "35-37") + kept(NAA, "2") + kept(NA, "38") + kept(MA, "9-11")
     + kept(IM4, "15-18") + kept(("The Order", 2007), "1-4") + kept(ATI, "1-3")
     + groups("worldwarhulk")
     + kept(ATI, "6-7") + kept(("Avengers: The Initiative Annual", 2008), "1") + kept(ATI, "8-13")
     + kept(("Lockjaw and the Pet Avengers", 2009), "1-4") + kept(ILL, "1-5") + kept(("Secret Invasion Prologue", 2008), "1"))
r["marks"].append({"i": at(WWH, "1"), "t": "World War Hulk (2007)", "k": "e"})

r["items"], r["series"] = final, [list(s) for s in S]
r["marks"].sort(key=lambda m: m["i"])
r["rev"] = len(steps)
r["source"] = "Comic Book Reading Orders (CBRO), Complete Marvel Reading Order (CMRO) y League of Comic Geeks, vía CBL-ReadingLists"
json.dump(r, open(path, "w"), separators=(",", ":"), ensure_ascii=False)

# MARK: ruta Todo Marvel (solo tipos)
mp = os.path.join(OUT, "ruta-marvel.json"); m = json.load(open(mp)); up = {i for st in STORIES for g in st["groups"] if g[0] == "epilogue" for i in ids(g[1], g[2])}
for x in m["items"]:
    if x[0] in up and x[3] == 0: x[3] = 1
json.dump(m, open(mp, "w"), separators=(",", ":"), ensure_ascii=False)

# MARK: historias.json y revisión del orden
stories = []
for st in STORIES:
    L = lists[st["id"]]; G = []
    core = [i for s, v, t in CORE[st["id"]] for i in ids((s, v), t)]
    print("\n##", st["title"], {n: len(l) for n, l in L.items()})
    used = set()
    for role, s, t, why, when, note, kind in st["groups"]:
        g = ids(s, t); used |= set(g)
        # Por código o por nombre (alguna lista usa otro código para el mismo número).
        found = [sum(any(x[3] == i or x[:3] == (s[0], s[1], k) for x in l) for l in L.values()) for i, k in zip(g, rng(t))]
        e = {"r": role, "ids": g, "w": why, "a": when}
        if L: e["f"] = [min(found), max(found)]
        if note: e["n"] = note
        G.append(e)
        def place(l):
            at = {x[3]: k for k, x in enumerate(l)}; C = [at[c] for c in core if c in at]; P = [at[i] for i in g if i in at]
            if not P or not C: return "-"
            return "/".join(sorted({"antes" if p < C[0] else "después" if p > C[-1] else f"tras {sum(c <= p for c in C)}" for p in P}))
        print(f"  {role:14}{s[0]} {t:8}", {n: place(l) for n, l in {**L, 'CMRO': cmro}.items()}, "listas", e.get("f"))
    for n, l in L.items():
        print("   en", n, "y sin papel:", [f"{x[0]} {x[2]}" for x in l if x[3] not in used])
    stories.append({"id": st["id"], "title": st["title"], "kind": st["kind"], "year": st["year"], "about": st["about"],
                    "lists": list(L), "groups": G})
seen = [i for s in stories for g in s["groups"] for i in g["ids"]]
assert len(seen) == len(set(seen))
json.dump({"stories": stories, "moves": {"avengers": {"rev": len(steps), "steps": steps}}},
          open(os.path.join(OUT, "historias.json"), "w"), indent=1, ensure_ascii=False)
