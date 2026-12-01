-- German first, English as translation.
-- title/description hold the primary (German) text; title_en/description_en
-- the optional English version, shown when the app runs in English.
ALTER TABLE quest ADD COLUMN title_en VARCHAR(255);
ALTER TABLE quest ADD COLUMN description_en VARCHAR(1000);

-- Three hand-picked starter quests so the daily quest is never empty on day
-- one. Approved (active) from the start; creator is the DayQuest team.
INSERT INTO quest (uuid, creator_uuid, creator_username, title, description,
                   title_en, description_en, active, deleted, created_at)
VALUES
  (gen_random_uuid(), NULL, 'DayQuest',
   'Kauf einem obdachlosen Menschen etwas zu essen',
   'Frag, worauf die Person Lust hat, und kauf es ihr. Filme dich oder das Essen, aber nicht ihr Gesicht, außer sie sagt ausdrücklich Ja.',
   'Buy a homeless person some food',
   'Ask what they would like and buy it for them. Film yourself or the food, not their face, unless they clearly say yes.',
   TRUE, FALSE, NOW()),
  (gen_random_uuid(), NULL, 'DayQuest',
   'Kauf nur eine einzige Traube',
   'Geh in einen Supermarkt, nimm genau eine Traube und bezahl sie an der Kasse, als wäre es das Normalste der Welt.',
   'Buy just one grape',
   'Walk into a supermarket, take exactly one grape and pay for it at the checkout like it is the most normal thing in the world.',
   TRUE, FALSE, NOW()),
  (gen_random_uuid(), NULL, 'DayQuest',
   'Frag einen Fremden nach seinem besten Lebensrat',
   'Sprich jemanden an, den du nicht kennst, und frag nach dem besten Rat, den die Person je bekommen hat. Filme nur mit ihrem Okay.',
   'Ask a stranger for their best life advice',
   'Talk to someone you do not know and ask for the best advice they ever got. Only film them if they say okay.',
   TRUE, FALSE, NOW());
