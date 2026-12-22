# On-device identification: design and plant list

- Date: 2026-12-22
- Decision: [ADR 0017](../../adr/0017-on-device-identification-only.md)
- Status: proposal; nothing here is built yet

## What the user gets
1. **In the app, for everyone:** the model, the recognition data and the care information of all plants. Taking a photo,
   getting a name and getting advice work without internet.
2. **Photos when needed:** a reference photo loads from redjeplant.nl when it is shown and stays on the device.
   Without internet the user still gets the name and the advice, with the existing placeholder instead of a photo.
3. **Optional photo packs:** *Kamerplanten* and *Tuin*, chosen at first use or later in the settings. Plants kept both
   indoors and outdoors are in both packs; each photo is downloaded once.
4. **Unsure or not in the list:** the app shows the five most likely plants plus "none of these", which leads to search
   or to a plant with a name of the user's own.

### Texts
The app names what the user gains and what it costs, and nothing else. Proposed text for the packs (nl, en):
> **Foto's ook zonder internet.** Download de foto's van kamerplanten (13 MB) of tuinplanten (22 MB).
>
> **Photos without internet too.** Download the photos of houseplants (13 MB) or garden plants (22 MB).

The sizes come from the actual packs. No statements about logging or about what happens to photo requests (charter P7).

## Sizes
| Part | Now (282 plants) | With 412 plants |
|---|---|---|
| Model (fp16) | 18.8 MB | 18.8 MB for the same architecture; the budget stays 30 MB |
| Recognition vectors (768 × fp16) | 0.43 MB | 0.63 MB |
| Plant DB with care information, gzip | 0.27 MB | about 0.4 MB |
| Web only: ONNX Runtime (WASM, gzip) | 3.8 MB | 3.8 MB |
| Photo pack houseplants | 13.3 MB | about 13 MB |
| Photo pack garden | 12.0 MB | about 22 MB |
| All photos | 22.0 MB | about 32 MB |

Current sizes are measured from the releases and `onnxruntime-web` 1.31.1; the photo sizes with 412 plants assume the
current average of 81 KB per plant. On the web, the first photo identification therefore downloads about 23 MB once.

## Measurements
Current model (`id-model-2026.12.22`), one text vector per plant made with the same prompt and text encoder as the release.

| Test | Photos | Top-1 | Top-5 |
|---|---|---|---|
| Existing plants, 282 candidates | 2,590 | 79.5% | 92.5% |
| Existing plants, 412 candidates | 2,590 | 79.3% | 91.7% |
| **Added plants, 412 candidates, no training** | 768 | **15.5%** | **55.7%** |
| Teacher (BioCLIP 2) on a sample of new plants | 98 | 87.8% | 92.9% |
| Current model on that same sample | 98 | 14.3% | 60.2% |

- **A longer list hardly hurts** the existing plants: 0.2 points of top-1.
- **New plants need training.** The model learned to separate the plants it was trained on, and calls new ones by the
  name of a known look-alike. The teacher does recognise them, so a run that includes them should close most of the gap.
  That is an expectation until it is measured.
- **A shortcut without training does not work:** adding the average of about five photos to each new plant's vector
  raised new plants to 54% top-1 but dropped the existing ones from 79% to 16%.
- **Boosting the user's interest is not worth it.** Tried with increasing strength, on 497 candidates: right interest
  +0.8 to +1.9 points of top-1, wrong interest -2.0 to -18.9 points before the boost becomes a hard filter.
- New test photos: up to 6 per plant from iNaturalist, CC0 or CC BY, one per photographer, ID confirmed by someone else,
  none in the training photos. The two sample rows drew from the full list of 215 plants considered (497 candidates).
  Like the existing test set, these are not photos from our users.

## Steps after approval
Each step is its own pull request.
1. **Plant data:** rows for the 130 plants, toxicity rules for the 98 genera that have none yet, reference photos. The
   Dutch and scientific names below are checked against Wikidata and GBIF here, and the list against the EU list of
   invasive species.
2. **Evaluation set:** up to 10 test photos per added plant, by photographers who are not in the training photos.
3. **Training:** one Kaggle run with all 412 plants. The larger model that is already planned fits in the same run, so it
   is best to **start that run after steps 1 and 2**. Go: ≥ 75% top-1 and ≥ 90% top-5 for the existing and the added
   plants separately. An added plant that stays weak is kept in search but listed in the model card.
4. **Release:** model and vectors pinned by the signed data manifest.
5. **Apps:** camera, candidate list, photo packs. The Android work is paused, so the web app comes first.

## Open point for the owner
**Small photos for everyone?** The candidate list is where people compare photos, and about one in five first guesses is
wrong. Thumbnails of all plants take 4 MB now and about 6 MB with 412 plants. Recommendation: put the thumbnails in the
app and let the packs hold only the large photos. This document follows the owner's choice so far: all photos are optional.

## Plants to add
130 plants: 29 perennials, 27 shrubs, 19 trees, 16 kitchen garden plants, 15 annuals, 8 bulbs, 7 conifers, 5 grasses, 4 climbers. Together with the current list: 412.

**How they are ranked.** There is no public sales ranking per garden plant that we could use. The list is a judgement of
what garden centres here commonly sell and people commonly grow, in two priority groups. Within a group, the order
follows how often iNaturalist users recorded the plant as *cultivated* per country (counts in the table, 2026-12-22),
as a share of each country's records, weighted NL 2, BE 1, DE 1, FR 0.5. Those counts favour parks and botanical gardens
and miss garden hybrids, so a low count does not mean a plant is rare in gardens.

**Few open photos** (cultivated, CC0 or CC BY, fewer than 25): *Viola cornuta* (2), *Fargesia murielae* (3), *Rubus fruticosus* (7), *Elaeagnus × submacrophylla* (9), *Begonia × tuberhybrida* (14), *Allium hollandicum* (18), *Calamagrostis × acutiflora* (20), *Delphinium elatum* (21). These will probably be recognised less well.

### Priority 1
| # | Scientific name | Dutch name | Group | NL | BE | DE | FR |
|---|---|---|---|---|---|---|---|
| 1 | *Prunus serrulata* | Japanse sierkers | Tree | 259 | 187 | 991 | 695 |
| 2 | *Cornus kousa* | Japanse kornoelje | Tree | 81 | 100 | 511 | 130 |
| 3 | *Alcea rosea* | Stokroos | Perennial | 107 | 67 | 255 | 390 |
| 4 | *Cotinus coggygria* | Pruikenboom | Shrub | 47 | 58 | 510 | 560 |
| 5 | *Liquidambar styraciflua* | Amberboom | Tree | 56 | 62 | 362 | 429 |
| 6 | *Fritillaria imperialis* | Keizerskroon | Bulb | 89 | 29 | 293 | 97 |
| 7 | *Centaurea cyanus* | Korenbloem | Annual | 74 | 49 | 231 | 219 |
| 8 | *Aucuba japonica* | Broodboom, Aucuba | Shrub | 80 | 57 | 96 | 217 |
| 9 | *Pyracantha coccinea* | Vuurdoorn | Shrub | 65 | 26 | 382 | 251 |
| 10 | *Solanum tuberosum* | Aardappel | Kitchen garden | 60 | 51 | 255 | 161 |
| 11 | *Berberis aquifolium* | Mahonia, Mahoniestruik | Shrub | 35 | 54 | 469 | 237 |
| 12 | *Magnolia × soulangeana* | Beverboom, Magnolia | Tree | 65 | 42 | 229 | 170 |
| 13 | *Pyrus communis* | Perenboom, Peer | Tree | 33 | 80 | 301 | 237 |
| 14 | *Ribes sanguineum* | Rode ribes, Sierbes | Shrub | 55 | 55 | 186 | 140 |
| 15 | *Dasiphora fruticosa* | Struikganzerik, Potentilla | Shrub | 22 | 42 | 572 | 127 |
| 16 | *Prunus avium* | Kersenboom, Zoete kers | Tree | 26 | 50 | 350 | 346 |
| 17 | *Euphorbia characias* | Wolfsmelk | Perennial | 36 | 35 | 152 | 646 |
| 18 | *Bistorta amplexicaulis* | Duizendknoop, Persicaria | Perennial | 57 | 38 | 114 | 44 |
| 19 | *Oenothera lindheimeri* | Prachtkaars, Gaura | Perennial | 29 | 50 | 173 | 331 |
| 20 | *Brassica oleracea* | Kool, Boerenkool | Kitchen garden | 34 | 32 | 258 | 210 |
| 21 | *Choisya ternata* | Mexicaanse oranjebloesem, Choisya | Shrub | 29 | 53 | 22 | 536 |
| 22 | *Chamaecyparis lawsoniana* | Californische cipres, Schijncipres | Conifer | 24 | 43 | 268 | 158 |
| 23 | *Viburnum opulus* | Gelderse roos | Shrub | 34 | 46 | 109 | 213 |
| 24 | *Hamamelis × intermedia* | Toverhazelaar | Shrub | 62 | 25 | 7 | 0 |
| 25 | *Campsis radicans* | Trompetbloem | Climber | 24 | 28 | 186 | 490 |
| 26 | *Hydrangea petiolaris* | Klimhortensia | Climber | 42 | 24 | 193 | 44 |
| 27 | *Corylus avellana* | Hazelaar | Shrub | 23 | 41 | 247 | 164 |
| 28 | *Prunus lusitanica* | Portugese laurierkers | Shrub | 41 | 25 | 79 | 246 |
| 29 | *Prunus domestica* | Pruimenboom, Pruim | Tree | 22 | 38 | 223 | 209 |
| 30 | *Hypericum calycinum* | Hertshooi, Hypericum | Shrub | 25 | 36 | 154 | 314 |
| 31 | *Cucurbita pepo* | Courgette, Pompoen | Kitchen garden | 24 | 43 | 155 | 229 |
| 32 | *Berberis thunbergii* | Zuurbes, Berberis | Shrub | 21 | 21 | 347 | 77 |
| 33 | *Picea abies* | Fijnspar, Kerstboom | Conifer | 7 | 42 | 335 | 195 |
| 34 | *Campanula poscharskyana* | Kruipklokje | Perennial | 34 | 31 | 137 | 84 |
| 35 | *Geranium macrorrhizum* | Rotsooievaarsbek | Perennial | 35 | 22 | 156 | 110 |
| 36 | *Parthenocissus tricuspidata* | Drievoudige wingerd, Oosterse wingerd | Climber | 26 | 22 | 169 | 297 |
| 37 | *Acer campestre* | Veldesdoorn, Spaanse aak | Tree | 21 | 37 | 204 | 146 |
| 38 | *Sambucus nigra* | Vlier | Shrub | 21 | 32 | 237 | 124 |
| 39 | *Salvia yangii* | Russische salie, Perovskia | Perennial | 15 | 30 | 191 | 397 |
| 40 | *Lamprocapnos spectabilis* | Gebroken hartje | Perennial | 24 | 31 | 192 | 146 |
| 41 | *Betula pendula* | Ruwe berk, Berk | Tree | 21 | 24 | 222 | 182 |
| 42 | *Crataegus monogyna* | Eenstijlige meidoorn, Meidoorn | Shrub | 30 | 36 | 101 | 65 |
| 43 | *Stachys byzantina* | Ezelsoor | Perennial | 14 | 40 | 167 | 212 |
| 44 | *Beta vulgaris* | Biet, Snijbiet | Kitchen garden | 17 | 36 | 165 | 170 |
| 45 | *Antirrhinum majus* | Leeuwenbek | Annual | 19 | 22 | 189 | 204 |
| 46 | *Iberis sempervirens* | Scheefbloem | Perennial | 13 | 30 | 162 | 101 |
| 47 | *Ribes uva-crispa* | Kruisbes | Kitchen garden | 22 | 18 | 134 | 40 |
| 48 | *Brunnera macrophylla* | Kaukasische vergeet-mij-nietje, Brunnera | Perennial | 22 | 17 | 118 | 55 |
| 49 | *Veronica speciosa* | Hebe, Struikveronica | Shrub | 29 | 15 | 13 | 131 |
| 50 | *Cotoneaster horizontalis* | Vlakke dwergmispel, Cotoneaster | Shrub | 13 | 28 | 109 | 80 |
| 51 | *Lonicera ligustrina* | Struikkamperfoelie, Lonicera nitida | Shrub | 10 | 25 | 142 | 108 |
| 52 | *Rheum rhabarbarum* | Rabarber | Kitchen garden | 11 | 26 | 126 | 108 |
| 53 | *Lupinus polyphyllus* | Lupine | Perennial | 24 | 10 | 84 | 73 |
| 54 | *Papaver rhoeas* | Klaproos | Annual | 20 | 13 | 112 | 68 |
| 55 | *Chaenomeles japonica* | Dwergkwee, Japanse sierkwee | Shrub | 10 | 20 | 170 | 77 |
| 56 | *Pisum sativum* | Erwt, Peul | Kitchen garden | 17 | 15 | 117 | 66 |
| 57 | *Phlox subulata* | Kruipphlox | Perennial | 8 | 21 | 168 | 75 |
| 58 | *Astrantia major* | Zeeuws knoopje | Perennial | 16 | 28 | 61 | 23 |
| 59 | *Cucumis sativus* | Komkommer | Kitchen garden | 16 | 13 | 116 | 71 |
| 60 | *Hyacinthoides hispanica* | Spaanse boshyacint | Bulb | 17 | 15 | 87 | 75 |
| 61 | *Lobularia maritima* | Zilverschildzaad, Alyssum | Annual | 13 | 23 | 81 | 89 |
| 62 | *Monarda didyma* | Bergamotplant, Monarda | Perennial | 28 | 4 | 44 | 21 |
| 63 | *Jacobaea maritima* | Zilverblad, Cineraria | Annual | 10 | 17 | 90 | 181 |
| 64 | *Canna indica* | Indisch bloemriet, Canna | Bulb | 14 | 14 | 74 | 147 |
| 65 | *Lactuca sativa* | Sla | Kitchen garden | 10 | 17 | 119 | 99 |
| 66 | *Ribes nigrum* | Zwarte bes | Kitchen garden | 11 | 24 | 88 | 55 |
| 67 | *Crocosmia × crocosmiiflora* | Montbretia | Bulb | 21 | 9 | 40 | 78 |
| 68 | *Cortaderia selloana* | Pampasgras | Grass | 11 | 11 | 120 | 109 |
| 69 | *Lonicera japonica* | Japanse kamperfoelie | Climber | 15 | 11 | 34 | 194 |
| 70 | *Phyllostachys aurea* | Goudbamboe | Grass | 17 | 6 | 59 | 142 |
| 71 | *Anemonoides blanda* | Oosterse anemoon | Bulb | 8 | 12 | 149 | 70 |
| 72 | *Thuja plicata* | Reuzenlevensboom | Conifer | 9 | 19 | 91 | 91 |
| 73 | *Aubrieta deltoidea* | Blauwkussen, Aubrieta | Perennial | 6 | 10 | 171 | 76 |
| 74 | *Gladiolus × hortulanus* | Gladiool | Bulb | 18 | 13 | 34 | 49 |
| 75 | *Papaver orientale* | Oosterse papaver | Perennial | 8 | 8 | 113 | 88 |
| 76 | *Symphyotrichum novi-belgii* | Herfstaster, Aster | Perennial | 8 | 16 | 64 | 41 |
| 77 | *Daucus carota* | Wortel, Peen | Kitchen garden | 9 | 4 | 105 | 51 |
| 78 | *Myosotis sylvatica* | Vergeet-mij-nietje | Annual | 9 | 11 | 66 | 38 |
| 79 | *Amelanchier × lamarckii* | Krentenboompje | Shrub | 7 | 22 | 45 | 0 |
| 80 | *Phaseolus vulgaris* | Sperzieboon, Boon | Kitchen garden | 9 | 9 | 73 | 36 |
| 81 | *Erigeron karvinskianus* | Muurfijnstraal | Perennial | 15 | 5 | 18 | 63 |
| 82 | *Campanula portenschlagiana* | Dalmatiëklokje, Klokjesbloem | Perennial | 4 | 13 | 75 | 81 |
| 83 | *Pinus mugo* | Bergden | Conifer | 5 | 6 | 101 | 36 |
| 84 | *Allium cepa* | Ui | Kitchen garden | 7 | 4 | 66 | 89 |
| 85 | *Iris × germanica* | Baardiris, Iris | Perennial | 6 | 3 | 35 | 123 |
| 86 | *Echinops ritro* | Kogeldistel | Perennial | 5 | 4 | 40 | 70 |
| 87 | *Begonia × tuberhybrida* | Knolbegonia | Annual | 8 | 3 | 8 | 11 |
| 88 | *Nassella tenuissima* | Vedergras, Stipa | Grass | 3 | 7 | 19 | 48 |
| 89 | *Lathyrus odoratus* | Reukerwt, Lathyrus | Annual | 6 | 3 | 16 | 13 |
| 90 | *Elaeagnus × submacrophylla* | Olijfwilg, Elaeagnus ebbingei | Shrub | 3 | 3 | 0 | 17 |
| 91 | *Glandularia × hybrida* | Hangverbena, Verbena | Annual | 2 | 5 | 7 | 0 |
| 92 | *Allium hollandicum* | Sierui | Bulb | 3 | 0 | 9 | 0 |
| 93 | *Helenium autumnale* | Zonnekruid, Helenium | Perennial | 2 | 2 | 9 | 0 |
| 94 | *Tiarella cordifolia* | Schuimbloem | Perennial | 2 | 0 | 7 | 0 |
| 95 | *Delphinium elatum* | Ridderspoor | Perennial | 0 | 0 | 17 | 19 |
| 96 | *Cupressus × leylandii* | Leylandcipres, Leylandii | Conifer | 0 | 0 | 0 | 10 |
| 97 | *Calamagrostis × acutiflora* | Struisriet | Grass | 0 | 0 | 0 | 0 |
| 98 | *Fargesia murielae* | Bamboe, Niet-woekerende bamboe | Grass | 0 | 0 | 0 | 0 |
| 99 | *Viola cornuta* | Hoornviooltje | Annual | 0 | 0 | 0 | 0 |
| 100 | *Rubus fruticosus* | Braam | Kitchen garden | 0 | 0 | 0 | 0 |

### Priority 2
| # | Scientific name | Dutch name | Group | NL | BE | DE | FR |
|---|---|---|---|---|---|---|---|
| 101 | *Ginkgo biloba* | Japanse notenboom, Ginkgo | Tree | 166 | 159 | 843 | 797 |
| 102 | *Araucaria araucana* | Apenboom, Slangenden | Conifer | 134 | 81 | 424 | 382 |
| 103 | *Salvia microphylla* | Struiksalie | Perennial | 103 | 72 | 53 | 1379 |
| 104 | *Prunus cerasifera* | Kerspruim | Tree | 39 | 64 | 481 | 429 |
| 105 | *Phlomis russeliana* | Brandkruid | Perennial | 83 | 37 | 177 | 50 |
| 106 | *Fritillaria meleagris* | Kievitsbloem | Bulb | 84 | 32 | 172 | 40 |
| 107 | *Zea mays* | Mais, Suikermais | Kitchen garden | 33 | 61 | 527 | 117 |
| 108 | *Acer platanoides* | Noorse esdoorn | Tree | 29 | 58 | 445 | 323 |
| 109 | *Platanus × hispanica* | Plataan, Dakplataan | Tree | 27 | 29 | 435 | 696 |
| 110 | *Hydrangea quercifolia* | Eikenbladhortensia | Shrub | 61 | 52 | 61 | 250 |
| 111 | *Kolkwitzia amabilis* | Koninginnenstruik | Shrub | 22 | 32 | 540 | 295 |
| 112 | *Juglans regia* | Walnoot | Tree | 26 | 37 | 447 | 239 |
| 113 | *Robinia pseudoacacia* | Acacia, Robinia | Tree | 34 | 31 | 360 | 223 |
| 114 | *Catalpa bignonioides* | Trompetboom, Boltrompetboom | Tree | 29 | 37 | 338 | 300 |
| 115 | *Magnolia grandiflora* | Groenblijvende magnolia | Tree | 24 | 24 | 91 | 1162 |
| 116 | *Cydonia oblonga* | Kweepeer | Tree | 23 | 38 | 321 | 267 |
| 117 | *Acanthus mollis* | Acanthus | Perennial | 35 | 28 | 131 | 470 |
| 118 | *Borago officinalis* | Komkommerkruid, Bernagie | Annual | 27 | 47 | 188 | 145 |
| 119 | *Eschscholzia californica* | Slaapmutsje | Annual | 27 | 42 | 161 | 231 |
| 120 | *Ceanothus thyrsiflorus* | Amerikaanse sering, Ceanothus | Shrub | 47 | 17 | 31 | 312 |
| 121 | *Tagetes erecta* | Groot afrikaantje | Annual | 33 | 25 | 157 | 265 |
| 122 | *Centranthus ruber* | Rode spoorbloem | Perennial | 29 | 23 | 183 | 294 |
| 123 | *Cynara cardunculus* | Artisjok, Kardoen | Kitchen garden | 29 | 27 | 105 | 406 |
| 124 | *Nigella damascena* | Juffertje-in-het-groen | Annual | 22 | 48 | 138 | 212 |
| 125 | *Salix babylonica* | Treurwilg | Tree | 24 | 31 | 152 | 223 |
| 126 | *Lavandula stoechas* | Kuiflavendel | Shrub | 36 | 18 | 69 | 129 |
| 127 | *Nandina domestica* | Hemelse bamboe, Nandina | Shrub | 25 | 24 | 41 | 397 |
| 128 | *Symphoricarpos albus* | Sneeuwbes | Shrub | 14 | 28 | 224 | 136 |
| 129 | *Cupressus sempervirens* | Italiaanse cipres | Conifer | 10 | 9 | 88 | 774 |
| 130 | *Lunaria annua* | Judaspenning | Annual | 30 | 17 | 113 | 99 |

### Next in line
Not in this round, in order: *Picea pungens*, *Veronicastrum virginicum*, *Kerria japonica*, *Actinidia chinensis*, *Laburnum anagyroides*, *Akebia quinata*, *Prunus persica*, *Thunbergia alata*, *Lythrum salicaria*, *Sorbus aucuparia*, *Campanula persicifolia*, *Agastache foeniculum*, *Deutzia scabra*, *Leucojum aestivum*, *Lysimachia punctata*, *Asplenium scolopendrium*, *Vinca major*, *Pinus sylvestris*, *Foeniculum vulgare*, *Cytisus scoparius*, *Euonymus europaeus*, *Abelia × grandiflora*, *Vicia faba*, *Salvia farinacea*, *Erysimum × cheiri*, *Ipomoea purpurea*, *Aruncus dioicus*, *Pulmonaria officinalis*, *Santolina chamaecyparissus*, *Cerastium tomentosum*, *Tradescantia virginiana*, *Salix integra*, *Liatris spicata*, *Viburnum × bodnantense*, *Primula veris*, *Physocarpus opulifolius*, *Euonymus alatus*, *Eryngium planum*, *Cyclamen hederifolium*, *Solanum melongena*, *Coreopsis verticillata*, *Juniperus communis*, *Yucca filamentosa*, *Scilla siberica*, *Cucurbita maxima*, *Humulus lupulus*, *Eranthis hyemalis*, *Aconitum napellus*, *Ageratum houstonianum*, *Asparagus officinalis*, *Ranunculus asiaticus*, *Osmanthus heterophyllus*, *Eruca vesicaria*, *Portulaca grandiflora*, *Gazania rigens*, *Caryopteris × clandonensis*, *Helichrysum petiolare*, *Allium ampeloprasum*, *Callicarpa bodinieri*, *Gypsophila paniculata*, *Picea glauca*, *Allium sativum*, *Phormium tenax*, *Daphne mezereum*, *Artemisia dracunculus*, *Escallonia rubra*, *Spinacia oleracea*, *Jasminum officinale*, *Iris sibirica*, *Malva × clementii*, *Epimedium × versicolor*, *Raphanus sativus*.

For southern France, when that becomes a target: *Cercis siliquastrum*, *Albizia julibrissin*, *Eriobotrya japonica*, *Lagerstroemia indica*, *Punica granatum*, *Arbutus unedo*, *Melaleuca citrina*, *Diospyros kaki*, *Plumbago auriculata*, *Pittosporum tobira*, *Myrtus communis*, *Cistus × purpureus*.
