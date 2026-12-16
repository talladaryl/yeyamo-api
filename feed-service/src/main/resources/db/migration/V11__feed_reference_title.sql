-- Le titre de l'element associe a une publication, fige a l'ecriture.
--
-- C6 0.3. La carte « Associe a » du fil s'affichait sans titre : le type et
-- l'identifiant etaient bien projetes, le titre ne l'etait pas. Le fil montrait
-- donc « Lieu » sans dire lequel, alors que la page de detail, servie par
-- content-service, affichait le nom.
--
-- Le titre n'est pas relu par carte : content-service le fige au moment de
-- l'ecriture de la publication (colonne `reference_title`, migration V16 de ce
-- service) et le porte dans l'evenement. Le fil le recopie. Un titre qui change
-- plus tard chez le proprietaire de l'element ne remonte donc pas ici -- c'est
-- le prix d'une carte de fil qui ne declenche aucune lecture reseau, et c'est
-- la meme regle que pour la page de detail.
--
-- Nullable sans valeur par defaut : les publications deja projetees n'ont pas
-- de titre, et la carte sait se contenter du libelle du type.
ALTER TABLE feed_posts
    ADD COLUMN IF NOT EXISTS reference_title VARCHAR(200);
