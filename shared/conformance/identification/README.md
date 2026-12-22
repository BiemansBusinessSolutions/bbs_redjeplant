# Identification vectors

What the shipped model must say about two photos, made by `ml/distill/reference.py` (see
[shared/identification](../../identification/README.md)). An app passes if it gives the same first plant and the same
`sure`, with similarities within 0.02.

Photos: iNaturalist [628303595](https://www.inaturalist.org/photos/628303595) (`monstera.jpg`) and
[510193985](https://www.inaturalist.org/photos/510193985) (`spathiphyllum.jpg`), both CC0. They are in the test split of
`ml/spike-d5/eval-set.tsv`, so the model was not trained on them.
