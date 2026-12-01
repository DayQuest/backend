-- German first, English as translation.
-- title/description hold the primary (German) text; title_en/description_en
-- the optional English version, served when the app asks for English.
ALTER TABLE quest ADD COLUMN title_en VARCHAR(255);
ALTER TABLE quest ADD COLUMN description_en VARCHAR(1000);

-- Starter quests from V3 were English: keep that as the translation, then
-- put the German text in the primary columns.
UPDATE quest SET title_en = title, description_en = description
WHERE creator_uuid IS NULL AND creator_username = 'DayQuest';

UPDATE quest q
SET title = t.title_de, description = t.description_de
FROM (VALUES
  ('Sunrise or sunset', 'Sonnenaufgang oder -untergang', 'Fang den Himmel bei Sonnenauf- oder -untergang ein und filme 10 Sekunden davon.'),
  ('Ten-minute walk', 'Zehn Minuten Spaziergang', 'Geh 10 Minuten spazieren, ohne Kopfhörer, und filme das Schönste, das dir auffällt.'),
  ('Cloud shapes', 'Wolkenbilder', 'Finde eine Wolke, die wie etwas aussieht, und zeig uns, was du siehst.'),
  ('New route home', 'Neuer Heimweg', 'Nimm einen Weg, den du noch nie gegangen bist, und filme ein Detail, das du entdeckst.'),
  ('Tiny garden', 'Mini-Garten', 'Finde eine Pflanze, die an einem unerwarteten Ort wächst, zum Beispiel in einer Ritze im Gehweg.'),
  ('Water sounds', 'Wassergeräusche', 'Nimm 10 Sekunden Wasser auf: Regen, einen Fluss, einen Brunnen oder den Wasserhahn.'),
  ('Look up', 'Schau nach oben', 'Filme das Spannendste, was gerade über deinem Kopf ist.'),
  ('Pocket nature', 'Natur für die Hosentasche', 'Sammle drei Dinge aus der Natur (Blatt, Stein, Feder) und arrangiere sie.'),
  ('Fresh air break', 'Frischluftpause', 'Geh fünf Minuten raus, atme dreimal tief durch und filme die Aussicht.'),
  ('Color hunt: red', 'Farbjagd: Rot', 'Finde fünf rote Dinge um dich herum und filme sie nacheinander.'),
  ('Color hunt: blue', 'Farbjagd: Blau', 'Finde fünf blaue Dinge in unter zwei Minuten und filme sie.'),
  ('Shadow play', 'Schattenspiel', 'Mach ein Schattentier oder eine Schattenform an der Wand und filme es.'),
  ('One-line drawing', 'Ein-Strich-Zeichnung', 'Zeichne etwas, ohne den Stift abzusetzen, und zeig das Ergebnis.'),
  ('Paper plane', 'Papierflieger', 'Falte einen Papierflieger und filme seinen besten Flug.'),
  ('Stack it', 'Stapel es', 'Bau den höchsten Turm, den du aus Sachen auf deinem Schreibtisch schaffst.'),
  ('Domino run', 'Dominoeffekt', 'Stell Bücher, Karten oder Bausteine in eine Reihe und filme, wie sie umfallen.'),
  ('Mini still life', 'Mini-Stillleben', 'Arrangiere drei Gegenstände so, dass sie wie ein Gemälde aussehen, und filme es.'),
  ('Doodle your mood', 'Zeichne deine Laune', 'Zeichne in 60 Sekunden, wie sich der heutige Tag anfühlt.'),
  ('Origami try', 'Origami-Versuch', 'Falte zum ersten Mal eine Origami-Figur, auch wenn es schiefgeht.'),
  ('Rhyme time', 'Reimzeit', 'Denk dir einen Vierzeiler über deinen Tag aus und sag ihn in die Kamera.'),
  ('Hum a tune', 'Summ ein Lied', 'Summ oder pfeif ein Lied und lass die anderen raten, welches es ist.'),
  ('Kitchen beat', 'Küchenbeat', 'Mach einen 10-Sekunden-Beat nur mit Küchenutensilien.'),
  ('Silent story', 'Stumme Geschichte', 'Erzähl eine kleine Geschichte in 15 Sekunden, ohne ein Wort zu sagen.'),
  ('Alphabet objects', 'Alphabet-Gegenstände', 'Finde Gegenstände, die mit A, B und C anfangen, und zeig sie.'),
  ('Learn a word', 'Lern ein Wort', 'Lern ein Wort in einer Sprache, die du nicht sprichst, und benutz es in einem Satz.'),
  ('Tongue twister', 'Zungenbrecher', 'Sag einen Zungenbrecher dreimal schnell hintereinander.'),
  ('Fact of the day', 'Fakt des Tages', 'Teile einen überraschenden Fakt, den du heute gelernt hast.'),
  ('Teach a trick', 'Bring uns was bei', 'Bring uns in 20 Sekunden etwas bei, das du gut kannst.'),
  ('Memory test', 'Gedächtnistest', 'Schau dir einen Raum 10 Sekunden lang an, schließ die Augen und zähl auf, was du noch weißt.'),
  ('Read a page', 'Lies eine Seite', 'Lies eine Seite aus einem Buch, das du noch nie aufgeschlagen hast, und verrate uns den besten Satz.'),
  ('Ten squats', 'Zehn Kniebeugen', 'Mach 10 saubere Kniebeugen.'),
  ('Plank challenge', 'Plank-Challenge', 'Halte einen Unterarmstütz so lange du kannst und zeig den Timer.'),
  ('Balance check', 'Gleichgewichtstest', 'Steh mit geschlossenen Augen so lange wie möglich auf einem Bein.'),
  ('Stretch break', 'Dehnpause', 'Mach eine Minute Ganzkörper-Dehnung.'),
  ('Stairs instead', 'Treppe statt Aufzug', 'Nimm heute überall die Treppe und filme ein Treppenhaus.'),
  ('Jumping jacks', 'Hampelmänner', 'Mach 20 Hampelmänner ohne Pause.'),
  ('Water check', 'Wasser-Check', 'Trink ein ganzes Glas Wasser und zeig deine Lieblingstasse.'),
  ('Juggle anything', 'Jonglier was', 'Versuch, zwei oder drei weiche Dinge zu jonglieren.'),
  ('Dance ten seconds', 'Zehn Sekunden tanzen', 'Tanz 10 Sekunden lang, als würde niemand zuschauen.'),
  ('Coin flip luck', 'Münzwurf-Glück', 'Wirf 10 Mal eine Münze und filme, wie oft Kopf kommt.'),
  ('Thank someone', 'Bedank dich', 'Bedank dich heute bei jemandem für eine Kleinigkeit und erzähl uns, wie es lief (ohne Gesichter).'),
  ('Compliment a stranger', 'Kompliment für Fremde', 'Mach jemandem ein ehrliches Kompliment und erzähl uns, wie die Person reagiert hat.'),
  ('Message an old friend', 'Schreib einem alten Freund', 'Schreib jemandem, mit dem du lange nicht gesprochen hast.'),
  ('Kind note', 'Netter Zettel', 'Hinterlass einen netten Klebezettel, den jemand finden kann.'),
  ('Help at home', 'Hilf zu Hause', 'Erledige eine Aufgabe im Haushalt, um die dich niemand gebeten hat.'),
  ('Gratitude three', 'Drei Mal Danke', 'Nenne drei Dinge, für die du heute dankbar bist.'),
  ('Tidy one spot', 'Räum eine Ecke auf', 'Räum eine Schublade, ein Regal oder eine Ecke auf. Zeig vorher und nachher.'),
  ('Make your bed', 'Mach dein Bett', 'Mach dein Bett so ordentlich wie im Hotel.'),
  ('Phone-free meal', 'Essen ohne Handy', 'Iss heute eine Mahlzeit ohne Handy und filme den Teller.'),
  ('Cook something new', 'Koch was Neues', 'Mach einen Snack, den du noch nie gemacht hast.'),
  ('Fruit art', 'Obst-Kunst', 'Leg aus Obst oder Gemüse ein Gesicht.'),
  ('Perfect toast', 'Der perfekte Toast', 'Mach die perfekteste Scheibe Toast, die du hinbekommst.'),
  ('Tea or coffee ritual', 'Tee- oder Kaffeeritual', 'Filme, wie du am liebsten dein warmes Getränk zubereitest.'),
  ('Desk tour', 'Schreibtisch-Tour', 'Zeig den einen Gegenstand auf deinem Schreibtisch, der eine Geschichte erzählt.'),
  ('Before and after', 'Vorher und nachher', 'Repariere etwas Kleines, das schon lange kaputt ist.'),
  ('Something old', 'Etwas Altes', 'Zeig das älteste Ding, das du besitzt, und warum du es behältst.'),
  ('Window view', 'Blick aus dem Fenster', 'Filme den Ausblick aus einem Fenster, aus dem du selten schaust.'),
  ('Slow motion', 'Zeitlupe', 'Filme etwas ganz Alltägliches in Zeitlupe.'),
  ('Reflection shot', 'Spiegelbild', 'Mach eine Aufnahme, in der eine Spiegelung die Hauptrolle spielt.'),
  ('Golden hour', 'Goldene Stunde', 'Filme irgendetwas im warmen Licht kurz vor Sonnenuntergang.'),
  ('Pattern finder', 'Musterjagd', 'Finde ein sich wiederholendes Muster in deiner Umgebung.'),
  ('Texture close-up', 'Textur ganz nah', 'Filme die spannendste Oberfläche, die du findest, ganz aus der Nähe.'),
  ('Symmetry', 'Symmetrie', 'Finde etwas perfekt Symmetrisches.'),
  ('Upside down', 'Kopfüber', 'Filme dein Zimmer aus einem ungewöhnlichen Winkel.'),
  ('Minute of quiet', 'Eine Minute Stille', 'Sitz eine Minute lang still und filme, was du hörst.'),
  ('Future you', 'Dein zukünftiges Ich', 'Sag einen Satz zu dir selbst in einem Jahr.'),
  ('Goal for the week', 'Wochenziel', 'Verrate uns ein kleines Ziel für diese Woche.'),
  ('Learn to whistle', 'Pfeifen lernen', 'Versuch, mit den Fingern zu pfeifen, oder zeig uns, wie es geht.'),
  ('Handstand attempt', 'Handstand-Versuch', 'Versuch einen Handstand an der Wand, sicher und auf weichem Boden.'),
  ('Speed tidy', 'Turbo-Aufräumen', 'Stell einen Zwei-Minuten-Timer und räum so viel auf, wie du schaffst.')
) AS t(title_en, title_de, description_de)
WHERE q.creator_uuid IS NULL AND q.creator_username = 'DayQuest' AND q.title_en = t.title_en;
