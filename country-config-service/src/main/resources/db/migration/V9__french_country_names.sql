-- F5.3. Le NOM DU PAYS, en français.
--
-- Le constat : l'écran du planning affichait « Aventure au Cameroon, 2 au
-- 6 janv. ». Le nom vient de cette table, et le semis d'origine y a écrit le nom
-- ANGLAIS -- V2 ligne 13, puis V8 pour les installations réparées. L'application
-- est entièrement en français ; elle affiche ce que le serveur lui donne, donc
-- c'est ici que le nom doit être juste.
--
-- Pourquoi un UPDATE, alors qu'une migration ne doit pas écraser une valeur
-- existante : la condition porte sur la valeur EXACTE posée par le semis. Un nom
-- qu'un administrateur aurait changé lui-même ne correspond pas à ce littéral et
-- n'est donc pas touché. Rejouer la migration ne fait rien : la deuxième fois,
-- plus aucune ligne ne correspond.
--
-- Seul le Cameroun est traité : c'est le seul pays ouvert (F4.1), et le seul dont
-- le nom soit affiché aujourd'hui. Les autres restent tels que le semis les a
-- écrits, pour ne pas décider à la place de celui qui les rouvrira.

UPDATE countries
SET name = 'Cameroun'
WHERE code = 'CM' AND name = 'Cameroon';

UPDATE countries
SET official_name = 'République du Cameroun'
WHERE code = 'CM' AND official_name = 'Republic of Cameroon';
