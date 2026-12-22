# Incursion

Mod NeoForge 1.21.1, autonome (rien d'autre à installer). Un **autre monde descend du ciel et percute le nôtre**,
raconté comme un film : signes avant-coureurs, apparition, approche de plus en plus rapide, orage, ciel qui se déchire,
météores, éclairs, derniers instants au ralenti, écran qui vole en éclats, l'impact, le blanc et le texte de fin, puis le
réveil dans les cendres. Pour les maîtres du jeu (`/incursion`, op niveau 2).

INSPIRÉ des « incursions » des comics Marvel (deux univers qui entrent en collision) ; tout le reste est original :
la mise en scène, les modèles, les textures (générées par `tools/`), les sons et le shader d'étalonnage.

## Commandes

| Commande | Effet |
|---|---|
| `/incursion lancer [minutes] [mondes] [rouge\|vert]` | Lance une incursion là où l'on regarde : une minute de signes avant-coureurs, puis l'autre monde apparaît et met `minutes` (10 par défaut, 1 à 120) à arriver au plus près. `mondes` : 1 ou 2 (deux univers à la fois). `rouge` : le ciel en feu des mondes qui se percutent ; `vert` : une lumière de sorcier. |
| `/incursion impact` | Les derniers instants (le monde ralentit pour de vrai), le silence, l'écran en éclats, l'impact et le blanc (qui reste jusqu'au `stop`). Tout est rasé à 150 blocs autour des joueurs ; personne n'est tué (jamais sous un demi-cœur). |
| `/incursion stop` | Avant l'impact : l'autre monde s'éloigne et disparaît. Après : tout le monde se réveille dans le blanc qui se dissipe, sons étouffés, sous une pluie de cendres. |
| `/incursion fin [texte\|aucune]` | Le texte tapé à la machine dans le blanc de l'impact (`\|` sépare les phrases ; par défaut « C'est donc comme ça que tout va se finir ? »). |
| `/incursion musique [son\|aucune]` | Une musique jouée en boucle chez tous les joueurs pendant l'incursion : n'importe quel son du jeu ou d'un pack de ressources (ex. `minecraft:music_disc.otherside`), coupée net au silence avant l'impact. |

## Ce qu'on voit

- **L'autre monde** : une vraie planète (jour, nuit et villes éclairées, nuages qui tournent, relief qui apparaît quand
  elle remplit le ciel, villes en feu puis failles de lave), son halo, son atmosphère qui brûle au contact de la nôtre.
- **Sa lune** (modèle 3D) : intacte au début, puis sa croûte se fissure de lumière, puis elle est déchirée en morceaux
  qui s'égrènent le long de son orbite, dans un nuage de poussière.
- **Une ceinture de rochers** (modèles 3D) arrachés à sa croûte, qui tournent autour d'elle, de plus en plus nombreux,
  leur face tournée vers elle brûlante.
- **Les météores** (modèles 3D) : roches basaltiques aux formes uniques, face avant chauffée à blanc, fissures en fusion,
  onde de choc en plasma, éclats arrachés, traînée de feu puis colonne de fumée.
- **Les impacts** : flash, boule de feu, onde de choc au sol, rochers projetés en arcs qui retombent en brûlant, cratère
  en fusion, puis colonne de poussière qui monte en champignon, éclairée par le feu, puis grise, puis qui se dissipe.
- **Les éclairs** : traceur qui descend de l'orage, puis l'arc ramifié (air lumineux, halo, corps, cœur blanc),
  boule de lumière et anneau au sol.
- **L'orage** : trois couches de nuages en volume, qui s'écartent autour de l'autre monde, éclairées par lui et par
  les éclairs ; ciel qui se déchire en montrant le monde à l'envers ; ombre de la planète sur le sol.

À reprendre : tout près d'un impact, le nuage de poussière est trop épais et trop long, il peut cacher l'écran.

Vue par tous les joueurs de la dimension où elle a été lancée ; gardée avec le monde (elle continue après un
redémarrage) ; chaque écran calcule où elle en est depuis l'heure du jeu, donc tout le monde voit la même chose.

## Télécharger

Chaque push construit le jar : onglet **Actions** du dépôt, dernier passage vert, artefact **incursion-jar**.

## Développement

- `python3 tools/incursion_assets.py` : la planète, le ciel, l'orage, le shader d'étalonnage et les sons (numpy, pillow,
  ffmpeg avec libvorbis).
- `python3 tools/visuals_assets.py` : les textures plus récentes (roche et fissures des météores, plasma, poussière).
- La CI compile, lance les GameTests sur un serveur sans écran, puis un vrai client (xvfb) qui joue chaque moment de
  l'incursion et le photographie dans le journal (`[SmokeShot]`, JPEG en base64).
