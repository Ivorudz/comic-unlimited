"""Lo que se decidió a mano para cada evento (lo usa historias_eventos.py).

Cada evento: id, título, tipo (arc = arco de una serie, crossover = historia repartida en varias series,
event = miniserie propia + tie-ins, banner = etapa con un mismo cartel), año, de qué se trata (sin spoilers) y:
  home       rutas que se ordenan con este evento (la primera es la principal)
  lists      nombre de las listas (si no es el del título); sources: solo de esas fuentes
  core       el centro, escrito a mano · coreall: todas las partes de esa lista · corefrom: las de core, en el orden de esa lista
  notcore, essential, prelude, epilogue, complementary, redskies: papeles escritos a mano ('Serie(año) 1-3,5; Otra(año) *')
  only       no toma de las listas nada que no esté escrito · skip: números que no son del evento
  add        qué papeles se suman si a la ruta le faltan ("all" = todos), igual para todas las rutas o {ruta: papeles}
"""
EVENTS = []
def E(id, title, kind, year, about, home, **k): EVENTS.append(dict(id=id, title=title, kind=kind, year=str(year), about=about, home=home, **k))

# Números que la lista de origen puso con el volumen equivocado.
REPLACE = [("avengers", ("Uncanny X-Men", 2013), ("Uncanny X-Men", 2011), {str(n) for n in range(11, 21)})]
# Historias ya revisadas a mano en la ruta de Avengers que también están en otra ruta: mismo orden y mismos papeles.
FOLLOW = [("xmen", "houseofm"), ("spiderman", "civilwar")]
# Listas de donde salen los códigos de números que no están en los órdenes maestros.
LEARN = ["Justice League 004", "Justice League 005", "Justice League 006", "Justice League 007"]

# Dónde empieza una era, si el número de antes quedó adentro de otra cosa.
STAGES = {("avengers", "Los héroes vuelven"): "Avengers(1998) 1", ("xmen", "Los héroes vuelven"): "The Uncanny X-Men(1981) 362",
          ("spiderman", "Los héroes vuelven"): "The Amazing Spider-Man(1963) 434", ("batman", "Después de Crisis"): "Batman(1940) 404"}
# Carteles de más: miniseries que se llaman como otro evento, o la previa del mismo.
NOMARK = {("avengers", "Spider-Verse (2015)"), ("spiderman", "Edge of Spider-Verse (2014)")}

# Tramos de una serie que quedaron lejos de su época: (ruta, números, detrás de cuál).
MOVE = [("xmen", "X-Man '96(1996) 1; Tales from the Age of Apocalypse(1996) 1-2; X-Man(1995) -1; Blink(2001) 1-4; X-Men: Age of Apocalypse(2005) 1", "X-Men Omega(1995) 1"),
        ("xmen", "Excalibur(1988) 87-99", "X-Men: Age of Apocalypse(2005) 1"), ("xmen", "Excalibur(1988) 101-125", "Onslaught: Epilogue(1997) 1")]

# MARK: Avengers
E("kreeskrull", "The Kree-Skrull War", "arc", 1971, "Dos imperios del espacio entran en guerra y la Tierra queda en el medio. Una de las grandes historias clásicas de los Avengers.",
  "avengers", lists=["1971kreeskrullwar"], coreall="CBRO", mark=True)
E("avengersdefenders", "The Avengers-Defenders War", "crossover", 1973, "Los dos equipos buscan lo mismo y terminan enfrentados. Va saltando de una serie a la otra.",
  "avengers", lists=["avengersdefenderswar"], coreall="CBRO")
E("galacticstorm", "Operation: Galactic Storm", "crossover", 1992, "Los Avengers se dividen en grupos para frenar una guerra en el espacio. Se cuenta en siete series a la vez.",
  "avengers", lists=["operationgalacticstorm"], coreall="CBRO", add="core")
E("bloodties", "Bloodties", "crossover", 1993, "Avengers y X-Men tienen que trabajar juntos en Genosha.", "avengers xmen", coreall="CBRO", add="core")
E("onslaught", "Onslaught", "event", 1996, "Una amenaza que nace muy cerca de los X-Men termina siendo un problema para todos los héroes.",
  "xmen avengers", lists=["onslaughtsaga"], corefrom="CBRO",
  core="Onslaught: X-Men(1996) 1; The Uncanny X-Men(1981) 335-336; X-Men(1991) 55-56; Onslaught: Marvel Universe(1996) 1",
  essential="The Avengers(1963) 400-402; Fantastic Four(1961) 415-416; X-Men(1991) 53-54; The Uncanny X-Men(1981) 333-334",
  prelude="X-Men(1991) 46,49-52; The Uncanny X-Men(1981) 322,332; X-Force(1991) 46,52,55-56; Cable(1993) 32-33; X-Man(1995) 15-17; X-Men Unlimited(1993) 11; Excalibur(1988) 99",
  epilogue="The Uncanny X-Men(1981) 337; X-Men(1991) 57; Onslaught: Epilogue(1997) 1", skip="X-Men(1991) 25",
  add={"xmen": "all", "avengers": "core"}, also={"avengers": "The Avengers(1963) 400-402"})
E("maximumsecurity", "Maximum Security", "event", 2000, "La Tierra se convierte en cárcel para criminales de otros planetas. Miniserie corta con muchos cruces.",
  "avengers", core="Maximum Security(2000) 1-3", prelude="Maximum Security Dangerous Planet(2000) 1", add="core prelude essential complementary")
E("initiative", "The Initiative", "banner", 2007, "Cómo queda el Universo Marvel después de Civil War: héroes registrados, equipos nuevos y otros escondidos.",
  "avengers", lists=["theinitiative"])
E("secretinvasion", "Secret Invasion", "event", 2008, "Los Skrulls, que pueden copiar a cualquiera, llevan tiempo infiltrados en la Tierra. Nadie sabe en quién confiar.",
  "avengers", core="Secret Invasion(2008) 1-8",
  essential="New Avengers(2004) 40-47; The Mighty Avengers(2007) 12-20",
  prelude="New Avengers: Illuminati(2007) 1-5; Captain Marvel(2007) 1-5; New Avengers(2004) 38-39; Avengers: The Initiative Annual(2008) 1; Secret Invasion Prologue(2008) 1; Secret Invasion Saga(2008) 1",
  epilogue="Secret Invasion: Dark Reign(2009) 1",
  skip="New Avengers(2004) 31-37; New Avengers Annual(2006) 2; The Mighty Avengers(2007) 7-11; Franklin Richards: Not-So-Secret Invasion(2008) 1; Skrulls!(2008) 1; Secret Invasion: War Of Kings(2009) 1; Secret Invasion Aftermath: Beta Ray Bill - The Green Of Eden(2009) 1",
  why={"New Avengers(2004) 40-47": "Muestra desde cuándo y cómo venían preparando la invasión. Completa lo que la miniserie no cuenta.",
       "The Mighty Avengers(2007) 12-20": "Qué estuvo haciendo Nick Fury y cómo se armó la invasión, contado de a pedazos.",
       "New Avengers: Illuminati(2007) 1-5": "Los secretos del grupo que toma decisiones por todos. De acá sale buena parte de Secret Invasion.",
       "Secret Invasion: Dark Reign(2009) 1": "La reunión que arranca la etapa siguiente, Dark Reign."})
E("utopia", "Utopia", "crossover", 2009, "Los X-Men y los Dark Avengers chocan en San Francisco. Pasa durante Dark Reign.",
  "xmen avengers", core="Dark Avengers/Uncanny X-Men: Utopia(2009) 1; The Uncanny X-Men(1981) 513; Dark Avengers(2009) 7; The Uncanny X-Men(1981) 514; Dark Avengers(2009) 8; Dark Avengers/Uncanny X-Men: Exodus(2009) 1",
  prelude="Dark X-Men: The Confession(2009) 1", epilogue="Dark Reign: The List - X-Men(2009) 1")
E("siege", "Siege", "event", 2010, "Norman Osborn va contra Asgard, la ciudad de Thor. Cierra la etapa Dark Reign.",
  "avengers", core="Siege(2010) 1-4", essential="New Avengers(2004) 61-64; Dark Avengers(2009) 13-16; The Mighty Avengers(2007) 35-36",
  slots={"Dark Avengers(2009) 13": 1, "Dark Avengers(2009) 14": 2, "Dark Avengers(2009) 15": 3, "Dark Avengers(2009) 16": 4},
  prelude="Siege: The Cabal(2010) 1; Origins of Siege(2009) 1", epilogue="New Avengers Finale(2010) 1; Sentry: Fallen Sun(2010) 1",
  redskies="Siege: Storming Asgard –– Heroes & Villains(2010) 1",
  why={"New Avengers(2004) 61-64": "El evento desde el lado de los New Avengers. Es el final de esa serie.",
       "Dark Avengers(2009) 13-16": "El equipo de Osborn por dentro, hasta el final de su serie.",
       "Siege: Storming Asgard –– Heroes & Villains(2010) 1": "Una guía de personajes, no una historia."})
E("darkreign", "Dark Reign", "banner", 2009, "Después de Secret Invasion, Norman Osborn queda a cargo de la seguridad de todos. No es una sola historia: es una etapa entera.",
  "avengers")
E("heroicage", "The Heroic Age", "banner", 2010, "Una etapa más luminosa después de Siege: los Avengers vuelven a juntarse con equipos nuevos.",
  "avengers", lists=["heroicage"], skip="Death of Dracula(2010) 1")
E("fearitself", "Fear Itself", "event", 2011, "Un dios olvidado despierta y se alimenta del miedo de la gente. Siete números y muchísimos cruces.",
  "avengers", core="Fear Itself(2011) 1-7", essential="Invincible Iron Man(2008) 504-509; Journey into Mystery(2011) 622-630",
  default="complementary", slots={"Avengers(2010) 13": 1, "Avengers(2010) 14": 3, "Avengers(2010) 15": 4, "Avengers(2010) 16": 5, "Avengers(2010) 17": 6, "New Avengers(2010) 14": 3, "New Avengers(2010) 15": 4, "New Avengers(2010) 16": 6},
  prelude="Fear Itself: Book of the Skull(2011) 1; Fear Itself: Sin's Past(2011) 1; The Mighty Thor(2011) 7; Invincible Iron Man(2008) 503",
  epilogue="Fear Itself(2011) 7.1,7.2,7.3", skip="Journey into Mystery(2011) 626.1; Fear Itself: Fellowship of Fear(2011) 1",
  why={"Invincible Iron Man(2008) 504-509": "La parte de Tony Stark, que después pesa en el final.",
       "Journey into Mystery(2011) 622-630": "Lo que hace Loki por atrás mientras los demás pelean. Es de lo más querido del evento.",
       "Fear Itself(2011) 7.1,7.2,7.3": "Cómo quedan Captain America, Thor y Iron Man."})
E("shatteredheroes", "Shattered Heroes", "banner", 2011, "Lo que les queda a los héroes después de Fear Itself.", "avengers")
E("avx", "Avengers vs. X-Men", "event", 2012, "La Fuerza Fénix vuelve a la Tierra y los dos equipos no se ponen de acuerdo en qué hacer.",
  "avengers xmen", lists=["avengersvsxmen"], core="Avengers Vs. X-Men(2012) 0-12", essential="Uncanny X-Men(2011) 11-20",
  prelude="Avengers: X-Sanction(2012) 1-4; Point One(2012) 1; Avengers(2010) 24.1", epilogue="AVX: Consequences(2012) 1-5",
  redskies="A-Babies vs. X-Babies(2012) 1", skip="Avengers Vs. X-Men: Infinite(2012) 1,6,10", add="core epilogue",
  why={"Uncanny X-Men(2011) 11-20": "La otra mitad del evento: qué piensa Cyclops y qué hacen los X-Men con ese poder.", "AVX: Consequences(2012) 1-5": "Qué pasa con cada uno cuando termina la pelea.", "A-Babies vs. X-Babies(2012) 1": "Un número en chiste, con todos de bebés."},
)
E("ageofultron", "Age of Ultron", "event", 2013, "Ultron ya ganó. Los pocos héroes que quedan buscan cómo cambiarlo.",
  "avengers", core="Age of Ultron(2013) 1-10", epilogue="Age of Ultron(2013) 10AI",
  why={"Age of Ultron(2013) 10AI": "La consecuencia para Hank Pym. Lleva a la serie Avengers A.I."})
E("infinity", "Infinity", "event", 2013, "Mientras los Avengers pelean lejos, en el espacio, Thanos llega a la Tierra.",
  "avengers", core="Infinity(2013) 1-6", essential="Avengers(2012) 18-23; New Avengers(2013) 8-12", prelude="Avengers(2012) 14-17; New Avengers(2013) 7",
  add="", why={"Avengers(2012) 18-23": "La guerra en el espacio. Se lee intercalada con la miniserie: es la mitad de la historia.",
       "New Avengers(2013) 8-12": "Lo que pasa en la Tierra. Se lee intercalada con la miniserie: es la otra mitad."})
E("inhumanity", "Inhumanity", "event", 2013, "Lo que cambia en el mundo después de Infinity: aparecen inhumanos por todos lados.",
  "avengers", core="Inhumanity(2013) 1-2", skip="Uncanny X-Men(2013) 15; Iron Man(2013) 20")
E("originalsin", "Original Sin", "event", 2014, "Alguien ataca al Vigilante, que veía todo, y salen a la luz secretos de los héroes.",
  "avengers", core="Original Sin(2014) 1-8", complementary="Original Sin(2014) 3.1,3.2,3.3,3.4,5.1,5.2,5.3,5.4,5.5", prelude="Original Sin(2014) 0",
  why={"Original Sin(2014) 0": "Quién es el Vigilante. Sirve si no lo conocés.",
       "Original Sin(2014) 3.1,3.2,3.3,3.4": "Hulk contra Iron Man: un secreto entre los dos.",
       "Original Sin(2014) 5.1,5.2,5.3,5.4,5.5": "Thor y Loki descubren algo de su familia."})
E("deathofwolverine", "Death of Wolverine", "event", 2014, "Una miniserie de cuatro números y lo que viene después para los que lo conocían.",
  "xmen avengers", core="Death of Wolverine(2014) 1-4", skip="Wolverine(2013) *; Wolverines(2015) *",
  epilogue="Death of Wolverine: Life After Logan(2014) 1")
E("axis", "AXIS", "event", 2014, "Avengers y X-Men se juntan contra Red Skull, y algo sale muy distinto a lo planeado.",
  "avengers", lists=["axis", "avengersandxmenaxis"], core="Avengers & X-Men: Axis(2014) 1-9",
  prelude="Uncanny Avengers(2012) 24-25; Captain America(2013) 22-25; Magneto(2014) 9-10; Loki: Agent of Asgard(2014) 6")
E("timerunsout", "Time Runs Out", "arc", 2014, "El final de lo que venían contando Avengers y New Avengers. Lleva directo a Secret Wars.",
  "avengers", solo=True, mark=True,
  core="Avengers(2012) 35; New Avengers(2013) 24; Avengers(2012) 36; New Avengers(2013) 25; Avengers(2012) 37; New Avengers(2013) 26; Avengers(2012) 38; New Avengers(2013) 27; Avengers(2012) 39; New Avengers(2013) 28; Avengers(2012) 40; New Avengers(2013) 29; Avengers(2012) 41; New Avengers(2013) 30; Avengers(2012) 42; New Avengers(2013) 31-32; Avengers(2012) 43; New Avengers(2013) 33; Avengers(2012) 44",
  complementary="Avengers World(2014) 17-21", why={"Avengers World(2014) 17-21": "Qué hacen los demás equipos mientras tanto."})
E("secretwars", "Secret Wars", "event", 2015, "Los mundos chocan y lo que queda es un planeta armado con pedazos de todos. Las miniseries muestran cada zona.",
  "avengers", core="Secret Wars(2015) 1-9", prelude="Free Comic Book Day 2015 (Secret Wars)(2015) 0",
  skip="A-Force(2016) 1-5", complementary="Spider-Verse(2015) 1-5; Secret Wars: Armor Wars(2015) ½",
  whys={"complementary": "Una zona de ese mundo armado con pedazos. Se lee sola: elegí las que te llamen."},
  why={**{f"{s}": "Los últimos días de esta serie antes de Secret Wars." for s in ["Black Widow(2014) 19-20", "Loki: Agent of Asgard(2014) 14-17", "Captain America & the Mighty Avengers(2014) 8-9", "Ms. Marvel(2014) 16-19", "Magneto(2014) 18-21", "The Punisher(2014) 19-20", "Ant-Man: Last Days(2015) 1", "Silk(2015) 7", "Silver Surfer(2014) 13-15"]}})
E("standoff", "Avengers: Standoff!", "event", 2016, "Un pueblo demasiado perfecto esconde un secreto de S.H.I.E.L.D. Es corto y prepara lo que sigue.",
  "avengers", lists=["avengersstandoff"], core="Avengers Standoff: Welcome to Pleasant Hill(2016) 1; Avengers Standoff: Assault On Pleasant Hill Alpha(2016) 1; Avengers Standoff: Assault On Pleasant Hill Omega(2016) 1",
  essential="Captain America: Sam Wilson(2015) 7-8", epilogue="Captain America: Sam Wilson(2015) 9; Illuminati(2015) 7",
  why={"Captain America: Sam Wilson(2015) 7-8": "La parte de los dos Captain America, que pesa en todo lo que viene."})
E("civilwarii", "Civil War II", "event", 2016, "Alguien puede ver el futuro. ¿Está bien frenar algo antes de que pase? Los héroes vuelven a dividirse.",
  "avengers", core="Civil War II(2016) 0-8", prelude="International Iron Man(2016) 4; The Totally Awesome Hulk(2015) 7-8; Invincible Iron Man(2015) 6-11; Ultimates(2015) 7; Free Comic Book Day 2016 (Civil War II)(2016) 1",
  epilogue="Civil War II: The Oath(2017) 1")
E("secretempire", "Secret Empire", "event", 2017, "Hydra toma el poder con la última persona que nadie esperaba al frente.",
  "avengers", core="Secret Empire(2017) 0-10", essential="Captain America: Steve Rogers(2016) 17-19; Captain America: Sam Wilson(2015) 22-24",
  prelude="Captain America: Steve Rogers(2016) 15-16; Captain America: Sam Wilson(2015) 21; Free Comic Book Day 2017 (Secret Empire)(2017) 1; The Amazing Spider-Man(2015) 25",
  epilogue="Secret Empire Omega(2017) 1", skip="Champions(2016) 12; Avengers(2016) 11; U.S.Avengers(2017) 10",
  why={"Captain America: Steve Rogers(2016) 17-19": "Lo que piensa el que está al frente. Va pegado a la miniserie.",
       "Captain America: Sam Wilson(2015) 22-24": "La resistencia, contada por el otro Captain America."})
E("waroftherealms", "The War of the Realms", "event", 2019, "Los enemigos de Thor invaden la Tierra. Es lo que venía preparando su serie desde hacía años.",
  "avengers", lists=["waroftherealms"], core="War of the Realms(2019) 1-6", essential="Thor(2018) 12-14; Avengers(2018) 18-20",
  epilogue="War of the Realms Omega(2019) 1; Thor(2018) 15", skip="Loki(2019) 1; Valkyrie: Jane Foster(2019) 1; Punisher Kill Krew(2019) 1",
  why={"Thor(2018) 12-14": "La historia de los que rodean a Thor durante la guerra."})
E("empyre", "Empyre", "event", 2020, "Kree y Skrulls se unen y vienen hacia la Tierra. Avengers y Fantastic Four quedan en el medio.",
  "avengers xmen", core="Empyre(2020) 1-6", prelude="Incoming!(2019) 1; Empyre: Avengers(2020) 0; Empyre: Fantastic Four(2020) 0",
  epilogue="Empyre: Aftermath Avengers(2020) 1; Empyre: Fallout Fantastic Four(2020) 1", skip="Road To Empyre: The Kree/Skrull War(2020) 1")
E("kinginblack", "King in Black", "event", 2020, "Knull, el dios de los simbiontes, llega a la Tierra. Cierra lo que venía contando la serie Venom.",
  "avengers xmen", core="King In Black(2020) 1-5", essential="Venom(2018) 31-34", epilogue="Venom(2018) 35",
  skip="Free Comic Book Day 2020 (Spider-Man/Venom)(2020) 1; King In Black Handbook(2021) 1; Beta Ray Bill(2021) 1; True Believers: King In Black: Iron Man/Doctor Doom(2020) 1; Black Cat(2019) 1-3; Guardians of the Galaxy(2019) 10; Deadpool(2018) 10",
  why={"Venom(2018) 31-34": "Eddie Brock y su hijo durante la invasión. Es la mitad de la historia.", "Venom(2018) 35": "Cómo termina para Venom."})
E("axe", "A.X.E.: Judgment Day", "event", 2022, "Avengers, X-Men y Eternals: un juicio decide si la humanidad merece seguir.",
  "avengers xmen", lists=["axejudgmentday"], core="A.X.E.: Judgment Day(2022) 1-6", essential="Immortal X-Men(2022) 5-7; X-Men: Red(2022) 5-7",
  prelude="A.X.E.: Eve of Judgment(2022) 1", epilogue="A.X.E.: Judgment Day Omega(2023) 1", skip="Free Comic Book Day 2022: Avengers/X-Men(2022) 1", add="core prelude epilogue",
  why={"Immortal X-Men(2022) 5-7": "Cómo deciden los que mandan entre los mutantes.", "X-Men: Red(2022) 5-7": "La guerra vista desde Marte. Es de los cruces más importantes."})
E("avengersassemble", "Avengers Assemble", "crossover", 2022, "El final de una etapa larga: se juntan las series Avengers y Avengers Forever.",
  "avengers", coreall="CBRO")
E("bloodhunt", "Blood Hunt", "event", 2024, "El sol se apaga y los vampiros salen a la calle. Miniserie de cinco números con muchos cruces.",
  "avengers", core="Blood Hunt(2024) 1-5", prelude="Free Comic Book Day 2024: Blood Hunt/X-Men(2024) 1; Vengeance of the Moon Knight(2024) 5", skip="Blood Hunt: Red Band(2024) 1-5")
E("xmanhunt", "X-Manhunt", "crossover", 2025, "Todos los equipos de X-Men buscan a la misma persona. Ocho partes, una por serie.", "xmen", coreall="LoCG")
E("oneworldunderdoom", "One World Under Doom", "event", 2025, "Doctor Doom se declara emperador del mundo… y a mucha gente le va mejor.",
  "avengers", core="One World Under Doom(2025) 1-9", skip="The Will of Doom(2026) 1; Luna Snow: World Tour(2026) 1; Dungeons of Doom(2026) 1-3", add="all")

# MARK: X-Men
E("phoenixsaga", "The Phoenix Saga", "arc", 1976, "Jean Grey vuelve distinta de una misión en el espacio.", "xmen", lists=["xmenphoenixsaga"], coreall="CBRO", mark=True)
E("darkphoenix", "The Dark Phoenix Saga", "arc", 1980, "La historia más famosa de los X-Men. Conviene leer antes The Phoenix Saga.", "xmen", lists=["xmendarkphoenixsaga"], coreall="CBRO", mark=True)
E("futurepast", "Days of Future Past", "arc", 1981, "Un mensaje llega desde un futuro terrible para los mutantes. Son solo dos números.", "xmen", lists=["xmendaysoffuturepast"], coreall="CBRO", mark=True)
E("mutantmassacre", "Mutant Massacre", "crossover", 1986, "Alguien ataca a los Morlocks, los mutantes que viven bajo la ciudad. El primer gran cruce de los X-Men.",
  "xmen", coreall="CBRO", notcore="Thor(1966) 373-374; Power Pack(1984) 27; Daredevil(1964) 238; The New Mutants(1983) 46")
E("fallofthemutants", "Fall of the Mutants", "event", 1988, "Tres historias a la vez, una por equipo: X-Factor, X-Men y New Mutants. No se cruzan entre sí.",
  "xmen", corefrom="CBRO", core="X-Factor(1986) 24-26; The Uncanny X-Men(1981) 225-227; The New Mutants(1983) 59-61",
  prelude="X-Factor(1986) 18-23", essential="The Uncanny X-Men(1981) 220-224; The New Mutants(1983) 55-58",
  why={"X-Factor(1986) 24-26": "La historia de X-Factor.", "The Uncanny X-Men(1981) 225-227": "La historia de los X-Men.", "The New Mutants(1983) 59-61": "La historia de los New Mutants.",
       "The Uncanny X-Men(1981) 220-224": "Lleva a los X-Men hasta su parte del evento.", "The New Mutants(1983) 55-58": "Lleva a los New Mutants hasta su parte del evento."})
E("inferno", "Inferno", "crossover", 1989, "Los demonios invaden Nueva York y todo pasa por dos personas muy cercanas a los X-Men.",
  "xmen", sources=["CBRO"], corefrom="CBRO", core="The Uncanny X-Men(1981) 239-243; X-Factor(1986) 36-39; The New Mutants(1983) 71-73; X-Terminators(1988) 1-4")
E("xtinction", "X-Tinction Agenda", "crossover", 1990, "Tres equipos de mutantes contra Genosha, un país que los esclaviza.", "xmen", lists=["xtinctionagenda"], coreall="CBRO")
E("muirisland", "Muir Island Saga", "crossover", 1991, "El Shadow King controla una isla llena de mutantes. Cierra una etapa muy larga.", "xmen", lists=["muirislandsaga"], coreall="CBRO", add="core")
E("xcutioner", "X-Cutioner's Song", "crossover", 1992, "Un ataque a Xavier pone a todos los equipos detrás de Cable. Doce partes y un cierre.", "xmen", lists=["xcutionerssong"], coreall="CBRO")
E("fatalattractions", "Fatal Attractions", "crossover", 1993, "Magneto vuelve y cada equipo tiene que elegir de qué lado está.", "xmen", coreall="CBRO")
E("phalanx", "Phalanx Covenant", "crossover", 1994, "Algo reemplaza a los X-Men de a uno. De acá sale el equipo Generation X.", "xmen", lists=["phalanxcovenant"], coreall="CBRO")
E("ageofapocalypse", "Age of Apocalypse", "event", 1995, "Un mundo donde Xavier no está y manda Apocalypse. Reemplazó a todas las series de X-Men durante cuatro meses.",
  "xmen", corefrom="LoCG", core="X-Men Alpha(1995) 1; Astonishing X-Men(1995) 1-4; X-Calibre(1995) 1-4; Gambit & The X-Ternals(1995) 1-4; Generation Next(1995) 1-4; Weapon X(1995) 1-4; Amazing X-Men(1995) 1-4; Factor X(1995) 1-4; X-Man(1995) 1-4; X-Men Omega(1995) 1",
  prelude="X-Men(1991) 38-41; The Uncanny X-Men(1981) 319-321; X-Factor(1986) 108-109; Cable(1993) 20",
  complementary="Tales from the Age of Apocalypse(1996) *; X-Man '96(1996) 1; X-Man(1995) -1; Blink(2001) 1-4; X-Men: Age of Apocalypse(2005) 1",
  whys={"complementary": "Suma detalles de ese mundo. Conviene leerlo después de lo principal."},
  why={"X-Men(1991) 38-41": "Legion Quest: cómo se llega a ese mundo.", "The Uncanny X-Men(1981) 319-321": "Legion Quest: cómo se llega a ese mundo.", "Cable(1993) 20": "Qué se siente justo antes de que todo cambie."})
E("zerotolerance", "Operation: Zero Tolerance", "crossover", 1997, "El gobierno le da vía libre a un plan contra los mutantes y ataca a todos los equipos a la vez.", "xmen", lists=["operationzerotolerance"], coreall="CBRO", add="core")
E("huntforxavier", "The Hunt for Xavier", "crossover", 1998, "Los X-Men se dividen para encontrar al Profesor.", "xmen", lists=["thehuntforxavier"], coreall="CBRO", add="core")
E("magnetowar", "Magneto War", "crossover", 1999, "Magneto le pone precio a la paz.", "xmen", coreall="CBRO", notcore="Magneto Rex(1999) 1-3", epilogue="Magneto Rex(1999) 1-3", add="core epilogue")
E("thetwelve", "Apocalypse: The Twelve", "crossover", 1999, "Apocalypse junta a los doce mutantes de una profecía. Lo de antes prepara el terreno.",
  "xmen", lists=["apocalypsethetwelve"], corefrom="CBRO", core="The Uncanny X-Men(1981) 376-377; Cable(1993) 75-76; X-Man(1995) 59-60; X-Men(1991) 96-97; Wolverine(1988) 146-147",
  epilogue="The Uncanny X-Men(1981) 378; Cable(1993) 77; Wolverine(1988) 148; X-Men Unlimited(1993) 26; X-Men(1991) 98", add="all", before="prelude",
  whys={"epilogue": "Ages of Apocalypse: qué deja la profecía."})
E("eveofdestruction", "Eve of Destruction", "crossover", 2001, "Magneto prepara un ataque y los X-Men están desarmados. Cierra la etapa antes de New X-Men.",
  "xmen", corefrom="CBRO", core="X-Men(1991) 111-113; The Uncanny X-Men(1981) 392-393", add="all", before="prelude")
E("decimation", "Decimation", "banner", 2006, "Lo que cambia para los mutantes después de House of M.", "xmen")
E("endangeredspecies", "Endangered Species", "crossover", 2007, "Beast busca cómo salvar a los mutantes. Se cuenta de a pocas páginas al final de cada número.",
  "xmen", lists=["xmenendangeredspecies"], coreall="CBRO", notcore="X-Men Endangered Species(2007) 1", skip="X-Men Endangered Species(2007) 1", add="core", at="The Uncanny X-Men(1981) 486")
E("messiahcomplex", "Messiah Complex", "crossover", 2007, "Nace la primera mutante en mucho tiempo y todos la buscan. Empieza una historia que sigue tres años.", "xmen", lists=["xmenmessiahcomplex"], coreall="CBRO")
E("dividedwestand", "Divided We Stand", "banner", 2008, "Los X-Men quedaron separados después de Messiah Complex. Cada serie sigue a uno.", "xmen", lists=["xmendividedwestand"], add="all")
E("manifestdestiny", "Manifest Destiny", "banner", 2008, "Los X-Men se mudan a San Francisco y arrancan de nuevo.", "xmen", lists=["xmenmanifestdestiny"], skip="Eternals(2008) 7-9; Runaways(2008) 10", add="all")
E("messiahwar", "Messiah War", "crossover", 2009, "Sigue a Cable y Hope: X-Force los va a buscar al futuro.", "xmen", coreall="CBRO", add="core")
E("nationx", "Nation X", "banner", 2009, "La vida en Utopia, la isla de los mutantes, después de Utopia.", "xmen", lists=["xmennationx"])
E("necrosha", "Necrosha", "crossover", 2009, "Los muertos de los X-Men vuelven, y no vienen en paz.", "xmen", coreall="CBRO", notcore="Dazzler(2010) 1; X Necrosha: The Gathering(2009) 1",
  prelude="X Necrosha: The Gathering(2009) 1", add="core prelude complementary")
E("secondcoming", "Second Coming", "crossover", 2010, "Hope vuelve al presente. Es el final de lo que empezó en Messiah Complex.", "xmen", lists=["xmensecondcoming"], coreall="CBRO",
  notcore="X-Men: Hellbound(2010) 1-3; X-Men: Blind Science(2010) 1; X-Factor(2006) 204-206")
E("curseofthemutants", "Curse of the Mutants", "event", 2010, "Los vampiros de todo el mundo contra los X-Men.", "xmen", core="X-Men(2010) 1-6", prelude="Death of Dracula(2010) 1",
  redskies="X-Men: Curse Of The Mutants Saga(2010) 1", add="core prelude complementary", why={"X-Men: Curse Of The Mutants Saga(2010) 1": "Un resumen para ponerse al día, no una historia."})
E("ageofx", "Age of X", "crossover", 2011, "Un mundo donde los X-Men nunca existieron. Se lee casi solo.", "xmen", corefrom="CBRO", core="Age of X: Alpha(2011) 1; X-Men: Legacy(2008) 245-247; New Mutants(2009) 22-24",
  epilogue="X-Men: Legacy(2008) 248-249", add="all")
E("schism", "Schism", "event", 2011, "Cyclops y Wolverine no se ponen de acuerdo en qué hacer con los más chicos. Parte al equipo en dos.", "xmen", lists=["xmenschism"], core="X-Men: Schism(2011) 1-5",
  prelude="X-Men: Prelude to Schism(2011) 1-4", epilogue="X-Men: Regenesis(2011) 1", why={"X-Men: Regenesis(2011) 1": "Quién se queda con cada uno."})
E("regenesis", "Regenesis", "banner", 2011, "Los dos equipos nuevos que salen de Schism.", "xmen", lists=["xmenregenesis"])
E("battleoftheatom", "Battle of the Atom", "crossover", 2013, "Los X-Men del pasado, del presente y del futuro se cruzan. Diez partes.", "xmen", sources=["CBRO"], coreall="CBRO")
E("jeangreytrial", "The Trial of Jean Grey", "crossover", 2014, "El espacio quiere juzgar a Jean por algo que todavía no hizo. Con los Guardians of the Galaxy.", "xmen", lists=["thetrialofjeangrey"], coreall="CBRO")
E("blackvortex", "The Black Vortex", "crossover", 2015, "X-Men y Guardians pelean por un espejo que da poderes de más.", "xmen", lists=["blackvortex"], coreall="CBRO", add="core")
E("apocalypsewars", "Apocalypse Wars", "banner", 2016, "Tres historias separadas, una por serie, con Apocalypse de fondo. No hace falta mezclarlas.", "xmen")
E("ivx", "Inhumans vs. X-Men", "event", 2016, "Lo que les da vida a los inhumanos enferma a los mutantes. No hay lugar para los dos.", "xmen", lists=["inhumansvsxmen"], core="IvX(2016) 0-6",
  prelude="Death of X(2016) 1-4", why={"Death of X(2016) 1-4": "Cómo empezó el conflicto."})
E("extermination", "Extermination", "event", 2018, "Alguien caza a los X-Men originales que habían llegado del pasado.", "xmen", solo=True, core="Extermination(2018) 1-5", epilogue="X-Men: The Exterminated(2018) 1")
E("ageofxman", "Age of X-Man", "event", 2019, "Un mundo perfecto para los mutantes, donde está prohibido encariñarse. Seis miniseries a la vez.", "xmen",
  core="Age of X-Man Alpha(2019) 1; Age of X-Man: The Marvelous X-Men(2019) 1-5; Age of X-Man Omega(2019) 1", prelude="Uncanny X-Men(2018) 1-10",
  whys={"complementary": "Otra cara de ese mundo. Se lee seguida, sin mezclar."}, why={"Uncanny X-Men(2018) 1-10": "X-Men Disassembled: cómo se llega a ese mundo."})
E("houseofx", "House of X / Powers of X", "arc", 2019, "El arranque de la etapa de Krakoa. Son dos miniseries que se leen intercaladas, como una sola.", "xmen", solo=True, mark=True,
  core="; ".join(f"House of X(2019) {n}; Powers of X(2019) {n}" for n in range(1, 7)))
E("xofswords", "X of Swords", "crossover", 2020, "Un torneo de espadas entre dos mundos. Veintidós partes en todas las series de X-Men.", "xmen", coreall="CBRO", only=True, prelude="Excalibur(2019) 12; X-Men(2019) 12")
E("hellfiregala", "Hellfire Gala", "crossover", 2021, "Una noche de fiesta en Krakoa, contada desde cada serie, y un anuncio enorme.", "xmen", skip="Cable(2020) 11", core="Planet-Size X-Men(2021) 1", corefrom="CBRO", essential="X-Men(2019) 21", why={"X-Men(2019) 21": "La fiesta por dentro. Presenta al equipo nuevo.", "Planet-Size X-Men(2021) 1": "El anuncio de la noche. Cambia todo para los mutantes."})
E("inferno2021", "Inferno", "arc", 2021, "Los secretos de Krakoa salen a la luz. Cierra lo que empezó House of X.", "xmen", lists=["inferno"], sources=["guía de Marvel"], core="Inferno(2021) 1-4", mark="siempre")
E("sinsofsinister", "Sins of Sinister", "crossover", 2023, "¿Qué pasa si gana Mister Sinister? Se ve a diez, cien y mil años.", "xmen", coreall="LoCG", notcore="Immortal X-Men(2022) 9-10", prelude="Immortal X-Men(2022) 9-10", add="core")

# MARK: Spider-Man
E("gwen", "The Night Gwen Stacy Died", "arc", 1973, "Dos números que cambiaron los cómics de superhéroes.", "spiderman", lists=["thenightgwenstacydied"], coreall="CBRO", mark=True)
E("kraven", "Kraven's Last Hunt", "crossover", 1987, "Kraven quiere demostrar, por última vez, que es mejor que Spider-Man. Seis partes en tres series.", "spiderman", lists=["kravenslasthunt", "spidermankravenslasthunt"],
  coreall="LoCG", epilogue="The Amazing Spider-Man: Soul of the Hunter(1992) 1")
E("maximumcarnage", "Maximum Carnage", "crossover", 1993, "Carnage escapa y arma su propia banda. Catorce partes.", "spiderman", coreall="CBRO")
E("clonesaga", "The Clone Saga", "crossover", 1994, "Vuelve el clon de Peter Parker. Es larguísima y muy discutida: va por todas las series de Spider-Man durante dos años.", "spiderman", lists=["secondclonesaga"], coreall="CBRO",
  notcore="The New Warriors(1990) 59-71; Green Goblin(1995) 1-3,13; Amazing Spider-Man Super Special(1995) 1; Spider-Man Super Special(1995) 1; Venom Super Special(1995) 1; Spectacular Spider-Man Super Special(1995) 1; Web of Spider-Man Super Special(1995) 1; Spider-Man/Punisher: Family Plot(1996) 1-2; Spider-Man Holiday Special(1995) 1; Venom: The Hunted(1996) 1; Daredevil(1964) 354; Scarlet Spider Unlimited(1995) 1; The Amazing Spider-Man '96(1996) 1; The Amazing Spider-Man(1963) 149,151; Spider-Man: The Lost Years(1995) 0-3",
  prelude="The Amazing Spider-Man(1963) 149,151; Spider-Man: The Lost Years(1995) 0-3", epilogue="Spider-Man: Redemption(1996) 1-4; Osborn Journals(1996) 1",
  why={"The Amazing Spider-Man(1963) 149,151": "Los números de 1975 donde aparece el clon por primera vez.", "Spider-Man: The Lost Years(1995) 0-3": "Qué hizo el clon todo ese tiempo."})
E("spideridentity", "Spider-Man: Identity Crisis", "crossover", 1998, "Buscado por la policía, Peter se inventa cuatro identidades nuevas a la vez.", "spiderman", lists=["spidermanidentitycrisis"], coreall="CBRO")
E("theother", "The Other", "crossover", 2005, "Peter se enferma y nadie sabe por qué. Doce partes en tres series.", "spiderman", lists=["spidermantheother"], coreall="CBRO")
E("backinblack", "Back in Black", "crossover", 2007, "Lo que hace Peter después de Civil War, otra vez de negro.", "spiderman", solo=True, core="The Amazing Spider-Man(1963) 539-543",
  complementary="Friendly Neighborhood Spider-Man(2005) 17-23; The Sensational Spider-Man(2006) 35-40", add="all",
  why={"Friendly Neighborhood Spider-Man(2005) 17-23": "Qué más le pasa a Peter por esos días.", "The Sensational Spider-Man(2006) 35-40": "Qué más le pasa a Peter por esos días."})
E("onemoreday", "One More Day", "crossover", 2007, "Peter tiene que tomar la decisión más difícil. Muy polémica: divide a los lectores hasta hoy.", "spiderman", coreall="CBRO")
E("spiderisland", "Spider-Island", "event", 2011, "Todo Nueva York amanece con poderes de araña.", "spiderman", core="The Amazing Spider-Man(1963) 667-672", prelude="The Amazing Spider-Man(1963) 666; Amazing Spider-Man: Infested(2011) 1",
  epilogue="The Amazing Spider-Man(1963) 673", skip="The Amazing Spider-Man(1963) 659-660,662-665; Free Comic Book Day 2011 (Spider-Man)(2011) 1")
E("goblinnation", "Goblin Nation", "arc", 2014, "El final de The Superior Spider-Man.", "spiderman", core="Superior Spider-Man(2013) 27-31", prelude="Superior Spider-Man(2013) 26", mark=True)
E("spiderverse", "Spider-Verse", "event", 2014, "Alguien caza a los Spider-Man de todos los mundos, y se juntan para defenderse.", "spiderman", core="The Amazing Spider-Man(2014) 9-15",
  lists=["spiderverse", "edgeofspiderverse"], complementary="Spider-Verse(2014) 1-2", slots={"Spider-Verse(2014) 1": 1, "Spider-Verse(2014) 2": 3}, prelude="Superior Spider-Man(2013) 32-33; Edge of Spider-Verse(2014) 1-5; The Amazing Spider-Man(2014) 7-8",
  skip="Guardians of the Galaxy: Free Comic Book Day(2014) 1",
  why={"Edge of Spider-Verse(2014) 1-5": "Presenta Spider-Man de otros mundos. En el #2 aparece Spider-Gwen."})
E("cloneconspiracy", "The Clone Conspiracy", "event", 2016, "Alguien ofrece devolver a los seres queridos. Peter tiene que decidir si es tan bueno como parece.", "spiderman", lists=["deadnomoretheclonesconspiracy", "deadnomorethecloneconspiracy"],
  core="The Clone Conspiracy(2016) 1-5", prelude="The Amazing Spider-Man(2015) 16-19", epilogue="The Clone Conspiracy Omega(2017) 1", essential="The Amazing Spider-Man(2015) 20-24", skip="Free Comic Book Day 2016 (Captain America)(2016) 1")
E("venominc", "Venom Inc.", "crossover", 2017, "Spider-Man y Venom contra alguien que quiere todos los simbiontes. Seis partes.", "spiderman", coreall="CBRO")
E("spidergeddon", "Spider-Geddon", "event", 2018, "La continuación de Spider-Verse.", "spiderman", core="Spider-Geddon(2018) 0-5", skip="Spider-Geddon Handbook(2018) 1")
E("absolutecarnage", "Absolute Carnage", "event", 2019, "Carnage busca a todos los que alguna vez tuvieron un simbionte. Sigue lo que venía contando la serie Venom.", "spiderman", core="Absolute Carnage(2019) 1-5",
  prelude="Free Comic Book Day 2019 (Spider-Man/Venom)(2019) 1", essential="Venom(2018) 17-20",
  skip="Venom(2018) 15-16; Symbiote Spider-Man(2019) 3; Deadpool(2018) 14; The Amazing Spider-Man(2018) 24; Fantastic Four(2018) 11; The Immortal Hulk(2018) 20; Black Cat(2019) 2; Captain Marvel(2019) 8; Invaders(2019) 7; Avengers(2018) 22")
E("darkweb", "Dark Web", "event", 2022, "Dos personas del pasado de Spider-Man y los X-Men vuelven a buscar lo que sienten que les sacaron.", "spiderman", core="Dark Web(2022) 1; The Amazing Spider-Man(2022) 15-18; Dark Web: Finale(2023) 1",
  prelude="The Amazing Spider-Man(2022) 14", skip="Free Comic Book Day 2022: Spider-Man/Venom(2022) 1; Venom(2021) 13; Mary Jane & Black Cat(2023) 3-5")
E("gangwar", "Gang War", "event", 2023, "Las bandas de Nueva York pelean por el poder, con los superhéroes prohibidos.", "spiderman", core="The Amazing Spider-Man: Gang War: First Strike(2024) 1; The Amazing Spider-Man(2022) 39-44",
  prelude="The Amazing Spider-Man(2022) 37-38; Miles Morales: Spider-Man(2022) 12", skip="The Amazing Spider-Man(2022) 45; Spider-Man Unlimited Infinity Comic(2023) 19-24")
E("venomwar", "Venom War", "event", 2024, "Padre e hijo pelean por el mismo simbionte.", "spiderman", sources=["CBRO", "LoCG"], core="Venom War(2024) 1-5", essential="Venom(2024) 36-37",
  skip="Free Comic Book Day 2024: Ultimate Universe/Spider-Man(2024) 1; Carnage(2022) 8", add="core")

# MARK: Batman
D = dict(dc=True)
E("crisis", "Crisis on Infinite Earths", "event", 1985, "Alguien está borrando universos enteros. El evento que reinició todo DC.", "batman", core="Crisis on Infinite Earths(1985) 1-12", **D)
E("lonelyplace", "A Lonely Place of Dying", "crossover", 1989, "Un chico descubre quién es Batman y cree que necesita ayuda. Cinco partes.", "batman", lists=["batmanalonelyplaceofdying"], coreall="CBRO", **D)
E("prodigal", "Prodigal", "crossover", 1994, "Otra persona se pone la capa por un tiempo. Viene después de Knightfall.", "batman", lists=["batmanprodigal"], coreall="CBRO", **D)
E("troika", "Troika", "crossover", 1995, "Batman vuelve con traje nuevo. Cuatro partes que cierran la etapa de Knightfall.", "batman", lists=["batmantroika"], coreall="CBRO", **D)
E("knightfall", "Knightfall", "crossover", 1993, "Bane estudia a Batman hasta encontrar cómo vencerlo. Es larga: Knightfall, Knightquest y KnightsEnd.", "batman", lists=["knightfallsaga"], coreall="CBRO", skip="Robin(1993) 0",
  notcore="Batman: Sword of Azrael(1992) 1-4; Batman: Vengeance of Bane Special(1993) 1; Showcase '93(1993) 7-8; Showcase '94(1994) 10; Justice League Task Force(1993) 5-6; Batman: Shadow of the Bat(1992) 21-23; Batman: Legends of the Dark Knight(1992) 59-61; Robin(1993) 1-5; Catwoman(1993) 6-7",
  prelude="Batman: Sword of Azrael(1992) 1-4; Batman: Vengeance of Bane Special(1993) 1; Batman(1940) 484-487", extra={"lista de lectores": ["Batman - Knightfall.cbl"]},
  slots={"Robin(1993) 1,2,5": "Detective Comics(1937) 668"}, add="core", also="Detective Comics(1937) 658", essential="Detective Comics(1937) 658; Batman: Shadow of the Bat(1992) 21-23; Batman: Legends of the Dark Knight(1992) 59-61; Justice League Task Force(1993) 5-6",
  why={"Batman: Sword of Azrael(1992) 1-4": "Presenta a Azrael, que va a importar mucho.", "Batman: Vengeance of Bane Special(1993) 1": "De dónde sale Bane.",
       "Justice League Task Force(1993) 5-6": "The Search: qué hace Bruce mientras tanto.", "Batman: Shadow of the Bat(1992) 21-23": "The Search: qué hace Bruce mientras tanto.", "Batman: Legends of the Dark Knight(1992) 59-61": "The Search: qué hace Bruce mientras tanto."}, **D)
E("contagion", "Contagion", "crossover", 1996, "Una enfermedad mortal llega a Gotham.", "batman", lists=["batmancontagion", "contagion"], coreall="CBRO", **D)
E("legacy", "Legacy", "crossover", 1996, "Sigue a Contagion: el origen de la enfermedad los lleva por el mundo.", "batman", lists=["batmanlegacy", "legacy"], coreall="CBRO", **D)
E("cataclysm", "Cataclysm", "crossover", 1998, "Un terremoto destruye Gotham. Prepara No Man's Land.", "batman", lists=["batmancataclysm", "cataclysm"], coreall="LoCG", default="complementary",
  whys={x: "Aftershock: la ciudad los días después del terremoto." for x in ("complementary", "essential")}, **D)
E("nomansland", "No Man's Land", "crossover", 1999, "Cortan a Gotham del resto del país y cada barrio queda en manos de alguien. Un año entero de historias.", "batman", lists=["batmannomansland", "nomansland"], corefrom="CBRO",
  core="Batman: No Man's Land(1999) 0-1; Batman(1940) 560-574; Detective Comics(1937) 727-741; Batman: Shadow of the Bat(1992) 80-94; Batman: Legends of the Dark Knight(1992) 116-126", skip="The Batman Chronicles(1995) 15", **D)
E("officerdown", "Officer Down", "crossover", 2001, "Alguien le dispara al comisionado Gordon.", "batman", lists=["batmanofficerdown", "officerdown"], coreall="CBRO", **D)
E("murderer", "Bruce Wayne: Murderer?", "crossover", 2002, "Encuentran a Bruce Wayne al lado de un cadáver.", "batman", lists=["brucewaynemurderer"], coreall="CBRO", **D)
E("fugitive", "Bruce Wayne: Fugitive", "crossover", 2002, "Sigue a Murderer?: Bruce escapa y su familia busca la verdad.", "batman", lists=["brucewaynefugitive"], coreall="CBRO", add="core", also="Batman(1940) 602", essential="Batman(1940) 602", **D)
E("hush", "Hush", "arc", 2002, "Alguien que conoce todos sus secretos usa a los enemigos de Batman en su contra. Muy recomendada para empezar.", "batman", solo=True, mark=True, core="Batman(1940) 608-619", **D)
E("identitycrisis", "Identity Crisis", "event", 2004, "Un crimen golpea a las familias de los héroes y destapa un secreto de la Liga.", "justiceleague batman", core="Identity Crisis(2004) 1-7", epilogue="JLA(1997) 115-119",
  skip="Teen Titans(2003) 21-23; Firestorm(2004) 1-5; Manhunter(2004) 2-4; The Flash(1987) 213", add="core", why={"JLA(1997) 115-119": "Crisis of Conscience: qué hace la Liga con lo que se supo."}, **D)
E("wargames", "War Games", "crossover", 2004, "Un plan sale mal y todas las bandas de Gotham entran en guerra. Tres actos.", "batman", lists=["batmanwargames"], coreall="CBRO",
  notcore="Detective Comics(1937) 790-796; Robin(1993) 126-128; Batman: The 12 Cent Adventure(2004) 1", prelude="Detective Comics(1937) 790-796; Robin(1993) 126-128; Batman: The 12 Cent Adventure(2004) 1",
  skip="Batgirl(2000) 53; Detective Comics(1937) 809-810; Batman(1940) 643-644", **D)
E("redhood", "Under the Red Hood", "arc", 2005, "Un enmascarado nuevo se queda con el crimen de Gotham y parece conocer bien a Batman.", "batman", solo=True, mark=True, core="Batman(1940) 635-641,645-650; Batman Annual(1961) 25", **D)
E("warcrimes", "War Crimes", "crossover", 2005, "Batman investiga algo que quedó sin cerrar en War Games.", "batman", lists=["batmanwarcrimes"], coreall="CBRO", **D)
E("infinitecrisis", "Infinite Crisis", "event", 2005, "Todo se rompe a la vez, y tiene que ver con Crisis on Infinite Earths. Antes hay cuatro miniseries que lo preparan.", "batman", core="Infinite Crisis(2005) 1-7",
  prelude="Countdown to Infinite Crisis(2005) 1; The OMAC Project(2005) 1-6; Villains United(2005) 1-6; Day of Vengeance(2005) 1-6; Rann/Thanagar War(2005) 1-6", add="core prelude",
  skip="Superman(1987) 216,219; Action Comics(1938) 826,829; Adventures of Superman(1987) 639,642; Wonder Woman(1987) 219",
  why={"Countdown to Infinite Crisis(2005) 1": "El que prende la mecha. Es el que más conviene leer antes.", "The OMAC Project(2005) 1-6": "El plan contra los héroes. De las cuatro, la más pegada a Batman."}, **D)
E("facetheface", "Face the Face", "crossover", 2006, "Batman vuelve a Gotham después de un año afuera. Ocho partes.", "batman", lists=["batmanfacetheface"], coreall="CBRO", **D)
E("rasalghul", "The Resurrection of Ra's al Ghul", "crossover", 2007, "Ra's al Ghul necesita un cuerpo nuevo y mira a la familia de Batman.", "batman", lists=["theresurrectionofrasalghul"], coreall="CBRO", skip="Detective Comics(1937) 840", **D)
E("batmanrip", "Batman R.I.P.", "arc", 2008, "Un grupo quiere destruir a Batman desde adentro de su cabeza.", "batman", solo=True, mark=True, core="Batman(1940) 676-681", **D)
E("finalcrisis", "Final Crisis", "event", 2008, "El mal ya ganó y los héroes se dan cuenta tarde. Es compleja: conviene leerla con sus dos cruces esenciales.", "batman", core="Final Crisis(2008) 1-7",
  prelude="DC Universe(2008) 0", essential="Final Crisis: Superman Beyond(2008) 1-2; Batman(1940) 682-683",
  skip="Final Crisis Sketchbook(2008) 1; Birds of Prey(1999) 118; The Flash(1987) 240-241; Teen Titans(2003) 59-60; Terror Titans(2008) 1-6; Superman/Batman(2003) 76; DC Universe: Last Will And Testament(2008) 1",
  why={"Final Crisis: Superman Beyond(2008) 1-2": "Sin esto, el final no se entiende.", "Batman(1940) 682-683": "Dónde está Batman durante el evento."}, **D)
E("cowl", "Battle for the Cowl", "event", 2009, "Gotham sin Batman: ¿quién se pone la capa?", "batman", lists=["battleforthecowl"], core="Batman: Battle for the Cowl(2009) 1-3", skip="Batman(1940) 687", **D)
E("returnbruce", "The Return of Bruce Wayne", "arc", 2010, "Un viaje por distintas épocas. Continúa Final Crisis.", "batman", solo=True, mark=True, core="Batman: The Return of Bruce Wayne(2010) 1-6",
  complementary="Bruce Wayne: The Road Home: Batman and Robin(2010) 1; Bruce Wayne: The Road Home: Red Robin(2010) 1; Bruce Wayne: The Road Home: Batgirl(2010) 1; Bruce Wayne: The Road Home: Outsiders(2010) 1; Bruce Wayne: The Road Home: Catwoman(2010) 1; Bruce Wayne: The Road Home: Commissioner Gordon(2010) 1; Bruce Wayne: The Road Home: Oracle(2010) 1; Bruce Wayne: The Road Home: Ra's al Ghul(2010) 1",
  whys={"complementary": "The Road Home: cómo está cada uno de la familia."}, **D)
E("flashpoint", "Flashpoint", "event", 2011, "Flash despierta en un mundo que no es el suyo. Después de esto DC arrancó de nuevo.", "batman", core="Flashpoint(2011) 1-5", prelude="The Flash(2010) 8-12", essential="Flashpoint: Batman Knight of Vengeance(2011) 1-3", first=1,
  whys={"complementary": "Cómo es ese mundo para otro personaje. Se lee sola."}, why={"Flashpoint: Batman Knight of Vengeance(2011) 1-3": "El Batman de ese mundo. La más recomendada de todas las miniseries."}, **D)
E("courtofowls", "The Court of Owls", "arc", 2011, "Una sociedad secreta maneja Gotham desde siempre y Batman no lo sabía. Buen lugar para empezar.", "batman", solo=True, mark=True, core="Batman(2011) 1-7", **D)
E("nightoftheowls", "Night of the Owls", "event", 2012, "En una sola noche, la Corte ataca a toda la familia de Batman. Cada serie cuenta un pedazo.", "batman", core="Batman(2011) 8-9", epilogue="Batman(2011) 10-11", complementary="Batman Annual(2012) 1", **D)
E("deathofthefamily", "Death of the Family", "event", 2012, "El Joker vuelve y va contra la familia de Batman.", "batman", core="Batman(2011) 13-17", **D)
E("requiem", "Requiem", "banner", 2013, "Cada serie se despide a su manera. Leelo después de Batman, Incorporated #8.", "batman", lists=["batmanrequiem"], **D)
E("zeroyear", "Zero Year", "event", 2013, "El primer año de Batman, contado de nuevo.", "batman", lists=["batmanzeroyear"], at="Batman(2011) 20", pull="prelude", core="Batman(2011) 21-27,29-33", prelude="Batman(2011) 0",
  whys={"complementary": "Qué hacía ese personaje durante el apagón de Zero Year."}, **D)
E("robinrises", "Robin Rises", "arc", 2014, "Batman va hasta Apokolips por su familia.", "batman", mark=True, core="Robin Rises: Omega(2014) 1; Batman and Robin(2011) 33-37; Robin Rises: Alpha(2014) 1", prelude="Batman and Robin(2011) 29-32", **D)
E("endgame", "Endgame", "event", 2014, "La última jugada del Joker de esta etapa.", "batman", lists=["batmanendgame"], core="Batman(2011) 35-40", **D)
E("monstermen", "Night of the Monster Men", "crossover", 2016, "Una tormenta y monstruos gigantes en Gotham. Seis partes.", "batman", lists=["nightofthemonstermen"], coreall="CBRO", **D)
E("metal", "Dark Nights: Metal", "event", 2017, "Batman abre una puerta a un multiverso oscuro, y de ahí salen Batman de pesadilla.", "batman", lists=["darknightsmetal"], core="Dark Nights: Metal(2017) 1-6", prelude="Dark Days: The Forge(2017) 1; Dark Days: The Casting(2017) 1",
  essential="Batman: Lost(2017) 1; Dark Knights Rising: The Wild Hunt(2018) 1", skip="Dark Nights: The Batman Who Laughs(2017) 1",
  why={"Batman: Lost(2017) 1": "Dónde está Batman entre número y número.", "Dark Knights Rising: The Wild Hunt(2018) 1": "Lleva directo al último número."}, **D)
E("heroesincrisis", "Heroes in Crisis", "event", 2018, "Un crimen en el lugar donde los héroes van a sanar.", "batman", core="Heroes In Crisis(2018) 1-9", skip="Batman(2016) 41-43,45-47; The Flash(2016) 51; Red Hood and the Outlaws Annual(2016) 2", **D)
E("cityofbane", "City of Bane", "arc", 2019, "Bane se queda con Gotham. Cierra la etapa que arranca en Batman (2016) #1.", "batman", mark=True, core="Batman(2016) 75-85", epilogue="Batman: Pennyworth R.I.P.(2020) 1", **D)
E("infected", "The Infected", "event", 2019, "El Batman Who Laughs contagia a seis héroes en secreto.", "batman", lists=["theinfected"], core="Batman/Superman(2019) 1-6", **D)
E("jokerwar", "The Joker War", "event", 2020, "El Joker se queda con toda la plata de Bruce Wayne, y con eso, con Gotham.", "batman", lists=["jokerwar"], core="Batman(2016) 95-100", **D)
E("deathmetal", "Dark Nights: Death Metal", "event", 2020, "Continúa Metal: el mundo ya es de los malos y hay que recuperarlo.", "batman", lists=["darknightsdeathmetal"], core="Dark Nights: Death Metal(2020) 1-7",
  redskies="Dark Nights: Death Metal Guidebook(2020) 1", skip="Dark Nights: Death Metal: The Multiverse Who Laughs(2021) 1", **D)
E("fearstate", "Fear State", "event", 2021, "El Espantapájaros y una policía privada ponen a Gotham al límite.", "batman", core="Batman: Fear State: Alpha(2021) 1; Batman(2016) 112-117; Batman: Fear State: Omega(2021) 1", skip="Harley Quinn(2021) 6", **D)
E("shadowwar", "Shadow War", "crossover", 2022, "Alguien mata con la cara de Deathstroke. Batman, Robin y él en una sola historia.", "batman", coreall="CBRO", notcore="Shadow War Zone(2022) 1", **D)
E("darkcrisis", "Dark Crisis on Infinite Earths", "event", 2022, "El mundo se queda sin la Liga de la Justicia.", "batman justiceleague", lists=["darkcrisisoninfiniteearths"], core="Dark Crisis(2022) 1-7",
  prelude="Justice League(2018) 75; Justice League: Road to Dark Crisis(2022) 1; Dark Crisis FCBD Special Edition 2022(2022) 0", skip="Aquamen(2022) 6", add={"batman": "core prelude", "justiceleague": "core prelude"},
  why={"Justice League(2018) 75": "Death of the Justice League: el punto de partida."}, **D)
E("knightterrors", "Knight Terrors", "event", 2023, "Todos quedan atrapados en sus pesadillas.", "batman", core="Knight Terrors: First Blood(2023) 1; Knight Terrors(2023) 1-4; Knight Terrors: Night's End(2023) 1",
  skip="Batman: The Brave and the Bold(2023) 3-4; Dawn of DC Knight Terrors FCBD Special Edition: 2023(2023) 1", add="core", slots={"Knight Terrors: Detective Comics(2023) 1-2": 2, "Knight Terrors: Robin(2023) 1-2": 2, "Knight Terrors: The Joker(2023) 1-2": 2}, also="Knight Terrors: Detective Comics(2023) 1-2; Knight Terrors: Robin(2023) 1-2; Knight Terrors: The Joker(2023) 1-2",
  whys={"complementary": "La pesadilla de ese personaje. Se lee sola."}, **D)
E("gothamwar", "The Gotham War", "crossover", 2023, "Catwoman encontró cómo bajar el crimen… y a Batman no le gusta nada.", "batman", lists=["gothamwar", "thegothamwar"], coreall="CBRO", skip="Batman/Catwoman: The Gotham War: Prelude - Batman Day Special Edition(2023) 1", **D)
E("absolutepower", "Absolute Power", "event", 2024, "Amanda Waller les saca los poderes a los héroes.", "batman", core="Absolute Power(2024) 1-4", prelude="Absolute Power 2024 FCBD Special Edition(2024) 1; Absolute Power: Ground Zero(2024) 1",
  skip="Suicide Squad: Dream Team(2024) 1-4; Superman(2023) 15; Green Arrow(2023) 13; The Flash(2023) 10", add="core", **D)

# MARK: Liga de la Justicia
E("breakdowns", "Breakdowns", "crossover", 1991, "El final de la Liga más graciosa: dieciséis partes entre las dos series.", "justiceleague", lists=["justiceleaguebreakdowns"], coreall="CBRO", **D)
E("onemillion", "DC One Million", "event", 1998, "La Liga del siglo 853 viene a invitar a la de hoy. Todas las series tuvieron un número 1.000.000.", "justiceleague", lists=["dconemillion"], core="DC One Million(1998) 1-4", essential="JLA(1997) 1000000",
  whys={"complementary": "Cómo es ese héroe en el siglo 853. Se lee solo.", "essential": "La Liga de las dos épocas."}, **D)
E("lightningsaga", "The Lightning Saga", "crossover", 2007, "La Liga y la Sociedad de la Justicia encuentran héroes que no deberían estar acá.", "justiceleague", lists=["lightningsaga"], coreall="CBRO", add="core", **D)
E("throneofatlantis", "Throne of Atlantis", "crossover", 2012, "Atlantis ataca la superficie y Aquaman queda en el medio.", "justiceleague", coreall="CBRO", **D)
E("trinitywar", "Trinity War", "crossover", 2013, "Las tres Ligas chocan por la caja de Pandora. Lleva directo a Forever Evil.", "justiceleague", corefrom="CBRO", core="Justice League(2011) 22-23; Justice League of America(2013) 6-7; Justice League Dark(2011) 22-23",
  skip="DC Comics - The New 52 FCBD Special Edition(2012) 1; Constantine(2013) 6-8", essential="Trinity of Sin: Pandora(2013) 1-3", **D)
E("foreverevil", "Forever Evil", "event", 2013, "El Sindicato del Crimen toma el mundo y los que quedan para defenderlo son los villanos.", "justiceleague", core="Forever Evil(2013) 1-7", essential="Justice League(2011) 24-29", redskies="Justice League of America(2013) 7.1,7.2,7.3,7.4; Justice League(2011) 23.1,23.2,23.3; Justice League Dark(2011) 23.1,23.2", first=1, complementary="Justice League(2011) 23.4", epilogue="Justice League(2011) 30",
  why={"Justice League(2011) 23.4": "La Sociedad Secreta, que prepara el terreno.", "Justice League(2011) 24-29": "Quiénes son los que tomaron el mundo. Va pegada a la miniserie."},
  whys={"redskies": "Un número suelto sobre un villano. Se puede saltear."}, **D)
E("darkseidwar", "Darkseid War", "arc", 2015, "Darkseid contra el Anti-Monitor, con la Liga en el medio.", "justiceleague", mark=True, lists=["darkseidwar", "justiceleaguedarkseidwar"], core="Justice League(2011) 40-50", prelude="Divergence FCBD Special Edition(2015) 1",
  essential="Justice League Darkseid War Special(2016) 1", **D)
E("jlvsss", "Justice League vs. Suicide Squad", "event", 2016, "La Liga descubre que existe el Escuadrón Suicida.", "justiceleague", core="Justice League vs. Suicide Squad(2016) 1-6", add="all", **D)
E("nojustice", "No Justice", "arc", 2018, "Cuatro equipos mezclados de héroes y villanos contra algo enorme. Abre la etapa nueva de la Liga.", "justiceleague", solo=True, mark=True, core="Justice League: No Justice(2018) 1-4", add="core", **D)
E("drownedearth", "Drowned Earth", "crossover", 2018, "Unos dioses del mar vienen a inundar la Tierra.", "justiceleague", coreall="CBRO", add="core", **D)

# Números que completan una serie principal, sin ser de un evento.
PLACE = {"justiceleague": [("JLA(1997) 91-125", 1), ("Justice League of America(2006) 11-60", 1), ("Justice League(2016) 1-43", 1), ("Justice League(2018) 1-75", 1)]}

# Frases para una serie (o para un papel en una serie), en cualquier evento.
WHY = {"Civil War II: Choosing Sides": "Cuentos cortos: de qué lado queda cada uno.", "Secret Invasion: Front Line": "La invasión contada por la gente común.",
       "Siege: Embedded": "El evento contado por un periodista que va con las tropas.", "AVX: VS": "Las peleas enteras que la miniserie muestra al pasar. Pura acción.",
       "Fear Itself: The Home Front": "Cuentos cortos: qué le pasa a la gente común.", "Secret Empire: Brave New World": "Cuentos cortos de cómo se vive bajo Hydra.",
       "War of the Realms: War Scrolls": "Cuentos cortos de la guerra.", "Secret Wars: Battleworld": "Cuentos cortos de distintas zonas.", "Secret Wars Journal": "Cuentos cortos de distintas zonas.",
       "Flashpoint: The World of Flashpoint": "Un recorrido por ese mundo.", "Infinity: Against the Tide": "Silver Surfer durante el evento."}
