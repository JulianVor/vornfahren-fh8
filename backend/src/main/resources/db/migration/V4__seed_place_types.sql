-- V4: Stammdaten Ortstypen (rank: grobe Hierarchie, kleiner = uebergeordnet)
INSERT INTO place_types (code, label_de, rank) VALUES
    ('COUNTRY',          'Staat / Land',                 10),
    ('KINGDOM',          'Koenigreich / Reich',           10),
    ('STATE',            'Bundesland / Staat im Bund',    20),
    ('PROVINCE',         'Provinz',                       25),
    ('GOVERNMENT_REGION','Regierungsbezirk / Landdrostei',30),
    ('DISTRICT',         'Kreis / Landkreis / Amt',       40),
    ('MUNICIPALITY',     'Gemeinde',                      50),
    ('TOWN',             'Stadt',                         50),
    ('VILLAGE',          'Dorf',                          60),
    ('LOCALITY',         'Ortsteil / Wohnplatz',          70),
    ('PARISH',           'Kirchspiel / Pfarrei',          45),
    ('OTHER',            'Sonstiges',                     99);
