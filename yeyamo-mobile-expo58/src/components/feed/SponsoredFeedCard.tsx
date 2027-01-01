import { useTypedT } from '@/features/language/useT';
import { memo, useEffect, useState } from 'react';
import { Image } from 'expo-image';
import { LinearGradient } from 'expo-linear-gradient';
import { useVideoPlayer, VideoView } from 'expo-video';
import { StyleSheet, Text, TouchableOpacity, View } from 'react-native';
import { useRouter, type Href } from 'expo-router';
import { Avatar } from '@/components/ui/Avatar';
import { Icon } from '@/components/ui/Icon';
import { useTrackAdClick } from '@/features/ads/useAds';
import { useExclusiveVideoPlayback } from '@/features/media/usePlayback';
import type { SponsoredFeedItem } from '@/features/feed/types';

/*
 * H2 2.1. Un encart sponsorise est une page du MEME fil.
 *
 * Ses trois medias -- la video, son affiche, et l'image fixe -- etaient figes en
 * `cover`, donc agrandis et rognes exactement comme les publications organiques.
 * Les laisser ainsi aurait donne deux cadrages differents dans un seul
 * defilement : une photo de partenaire zoomee entre deux publications affichees
 * en entier. La page garde sa hauteur plein ecran et son fond uni.
 */
function SponsoredFeedCardComponent({ item, height, isActive, bottomOverlayInset }: { item: SponsoredFeedItem; height: number; isActive: boolean; bottomOverlayInset: number }) {
  const translate = useTypedT();
  const router = useRouter();
  const trackClick = useTrackAdClick();
  const media = item.media[0];
  /**
   * CP 1.2. Le rappel de mise en place ne tourne QU'A LA CREATION du lecteur :
   * le `play()` qu'il contenait n'etait donc jamais suivi d'un `pause()` quand
   * la carte sortait de l'ecran. Avec `loop = true`, le son d'une publicite
   * continuait indefiniment. La lecture est maintenant decidee a chaque rendu
   * par le controleur, et la mise en place ne fait plus que regler la boucle.
   */
  const player = useVideoPlayer(media?.type === 'video' && isActive ? media.url : null, (instance) => { instance.loop = true; });
  useExclusiveVideoPlayback(`sponsored:${item.delivery_id}`, player, media?.type === 'video' && isActive);
  /** CP 1.3. Vrai jusqu'a la premiere image : la vignette tient l'affiche. */
  const [posterVisible, setPosterVisible] = useState(true);
  // CP 1.3. Sans cette affiche, l'intervalle entre l'attachement de la source et
  // la premiere image etait un rectangle noir, et il dure sur un reseau mobile.
  useEffect(() => {
    const subscription = player.addListener('statusChange', (payload) => {
      if (payload.status === 'readyToPlay' || payload.status === 'error') setPosterVisible(false);
    });
    return () => subscription.remove();
  }, [player]);
  useEffect(() => { setPosterVisible(true); }, [media?.url]);
  const open = () => {
    trackClick.mutate({ deliveryId: item.delivery_id, clickTrackingToken: item.click_tracking_token });
    const target = item.promoted_entity;
    const route = target.type === 'place' ? `/(places)/${target.id}` : target.type === 'event' ? `/(events)/${target.id}` : target.type === 'post' ? `/(post)/${target.id}` : `/(profile)/${target.id}`;
    router.push(route as Href);
  };
  return <View style={{ height }} className="bg-[#0A0A0A]">{media?.type === 'video' ? <><VideoView player={player} style={{ flex: 1 }} contentFit="contain" nativeControls={false} />{posterVisible && media.thumbnail_url ? <Image source={{ uri: media.thumbnail_url }} style={StyleSheet.absoluteFill} contentFit="contain" pointerEvents="none" /> : null}</> : <Image source={{ uri: media?.url }} style={{ flex: 1 }} contentFit="contain" />}<LinearGradient colors={['transparent', 'rgba(0,0,0,0.88)']} className="absolute inset-x-0 bottom-0 h-72" /><View className="absolute left-4 right-4" style={{ bottom: bottomOverlayInset + 8 }}><View className="mb-3 flex-row items-center"><Avatar uri={item.sponsor.avatar_url} displayName={item.sponsor.display_name} size={40} /><View className="ml-2 flex-1"><Text className="font-bold text-white">{item.sponsor.display_name}</Text><Text className="text-xs font-semibold text-white/70">{translate('feed.sponsored')}</Text></View><Icon name="megaphone-outline" size={20} color="#FFFFFF" /></View>{item.caption ? <Text className="mb-4 text-sm leading-5 text-white" numberOfLines={3}>{item.caption}</Text> : null}<TouchableOpacity onPress={open} className="flex-row items-center justify-center rounded-xl bg-[#EF4444] py-3.5"><Text className="font-bold text-white">{item.cta.label}</Text><Icon name="arrow-forward" size={18} color="#FFFFFF" /></TouchableOpacity></View></View>;
}

/** Rendered by the Feed's `renderItem`: memoized like the organic card so an
 * unrelated interaction never redraws a sponsored placement. All four props are
 * primitives or the item object itself. */
export const SponsoredFeedCard = memo(SponsoredFeedCardComponent);
SponsoredFeedCard.displayName = 'SponsoredFeedCard';
