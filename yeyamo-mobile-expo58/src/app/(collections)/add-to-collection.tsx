import { useTypedT } from '@/features/language/useT';
// ÉCRAN 4 - Ajouter un lieu à une collection
import { View, Text, TouchableOpacity, ScrollView, Image, Alert } from 'react-native';
import { SafeAreaView } from 'react-native-safe-area-context';
import { useRouter, useLocalSearchParams } from 'expo-router';
import { Ionicons } from '@expo/vector-icons';
import { useState } from 'react';
import { useCollectionSummaries, useAddPlaceToCollection } from '@/features/collections/useCollections';
import type { EntityId } from '@/types/api.types';
import { useThemeStore } from '@/features/theme/theme.store';

export default function AddToCollectionScreen() {
  const translate = useTypedT();
  const colors = useThemeStore((state) => state.colors);
  const router = useRouter();
  const params = useLocalSearchParams<{ placeId?: string; placeName?: string; placeImage?: string }>();
  
  const placeId = params.placeId || '';
  const placeName = params.placeName || 'La Falaise Resort'; // i18n-exempt: nom propre de l’établissement
  const placeImage = params.placeImage || 'https://images.unsplash.com/photo-1571896349842-33c89424de2d?w=400';

  const { data: collections, isLoading } = useCollectionSummaries();
  const addToCollection = useAddPlaceToCollection();

  const [selectedCollectionId, setSelectedCollectionId] = useState<EntityId | null>(null);
  const [isSubmitting, setIsSubmitting] = useState(false);

  const handleSave = async () => {
    if (!selectedCollectionId) {
      Alert.alert(translate('common.error'), translate('collections.selectACollection'));
      return;
    }

    setIsSubmitting(true);
    try {
      await addToCollection.mutateAsync({
        collection_id: selectedCollectionId,
        place_id: placeId,
      });

      Alert.alert(translate('common.success'), translate('collections.placeAddedToCollection'), [
        { text: translate('collections.gotIt'), onPress: () => router.back() },
      ]);
    } catch {
      Alert.alert(translate('common.error'), translate('collections.couldntAddThisPlaceToTheCollection'));
    } finally {
      setIsSubmitting(false);
    }
  };

  return (
    <SafeAreaView className="flex-1" style={{ backgroundColor: colors.background }} edges={['top']}>
      {/* Header */}
      <View className="px-4 py-3 border-b" style={{ borderColor: colors.border }}>
        <View className="flex-row items-center justify-between">
          <TouchableOpacity onPress={() => router.back()} disabled={isSubmitting}>
            <Text className="text-[#EF4444] text-base font-semibold">{translate('common.cancel')}</Text>
          </TouchableOpacity>
          <Text className="text-xl font-bold" style={{ color: colors.text }}>{translate('common.save')}</Text>
          <TouchableOpacity onPress={() => router.push('/(collections)/create')} disabled={isSubmitting}>
            <Text className="text-[#EF4444] text-base font-semibold">{translate('collections.new')}</Text>
          </TouchableOpacity>
        </View>
      </View>

      <ScrollView className="flex-1" showsVerticalScrollIndicator={false}>
        {/* Contexte du lieu */}
        <View className="px-4 py-4 border-b" style={{ borderColor: colors.border }}>
          <View className="flex-row items-center rounded-xl p-3" style={{ backgroundColor: colors.card }}>
            <Image source={{ uri: placeImage }} className="w-16 h-16 rounded-lg" />
            <View className="flex-1 ml-3">
              <Text className="font-semibold text-base" style={{ color: colors.text }}>{placeName}</Text>
              <Text className="text-sm" style={{ color: colors.textSecondary }}>{translate('collections.hotelResortKribi')}</Text>
              <View className="flex-row items-center mt-1">
                <Ionicons name="star" size={14} color="#F59E0B" />
                <Text className="text-sm ml-1" style={{ color: colors.text }}>4.8</Text>
                <Text className="text-sm ml-1" style={{ color: colors.textSecondary }}>{translate('collections.label208Reviews')}</Text>
              </View>
            </View>
          </View>
        </View>

        {/* Liste des collections */}
        <View className="px-4 py-4">
          <Text className="font-semibold text-lg mb-4" style={{ color: colors.text }}>{translate('collections.chooseACollection')}</Text>

          {isLoading ? (
            <View className="py-12">
              <Text className="text-center" style={{ color: colors.textSecondary }}>{translate('common.loading')}</Text>
            </View>
          ) : collections && collections.length > 0 ? (
            collections.map((collection) => (
              <TouchableOpacity
                key={collection.id}
                onPress={() => setSelectedCollectionId(collection.id)}
                className="flex-row items-center py-4 border-b" style={{ borderColor: colors.border }}
                activeOpacity={0.7}
              >
                {/* Image de la collection */}
                <View className="w-12 h-12 rounded-lg overflow-hidden mr-3">
                  {collection.cover_image_url ? (
                    <Image
                      source={{ uri: collection.cover_image_url }}
                      className="w-full h-full"
                      resizeMode="cover"
                    />
                  ) : (
                    <View className="w-full h-full items-center justify-center" style={{ backgroundColor: colors.elevated }}>
                      <Ionicons name="images-outline" size={20} color={colors.textSecondary} />
                    </View>
                  )}
                </View>

                {/* Informations */}
                <View className="flex-1">
                  <Text className="font-semibold text-base" style={{ color: colors.text }}>{collection.name}</Text>
                  <Text className="text-sm" style={{ color: colors.textSecondary }}>
                    {collection.places_count} {collection.places_count > 1 ? translate('collections.places') : translate('navigation.place')}
                  </Text>
                </View>

                {/* Radio button */}
                <View
                  className="w-6 h-6 rounded-full border-2 items-center justify-center"
                  style={
                    selectedCollectionId === collection.id
                      ? { borderColor: colors.primary, backgroundColor: colors.primary }
                      : { borderColor: colors.border }
                  }
                >
                  {selectedCollectionId === collection.id && (
                    <Ionicons name="checkmark" size={16} color={colors.onPrimary} />
                  )}
                </View>
              </TouchableOpacity>
            ))
          ) : (
            <View className="items-center py-12">
              <Ionicons name="albums-outline" size={64} color={colors.textSecondary} />
              <Text className="text-lg font-semibold mt-4" style={{ color: colors.text }}>{translate('collections.noCollections')}</Text>
              <Text className="text-center mt-2 px-8" style={{ color: colors.textSecondary }}>
                {translate('collections.createYourFirstCollection')}
              </Text>
              <TouchableOpacity
                onPress={() => router.push('/(collections)/create')}
                className="bg-[#EF4444] px-6 py-3 rounded-xl mt-6"
              >
                <Text className="font-semibold text-white">{translate('collections.createACollection')}</Text>
              </TouchableOpacity>
            </View>
          )}
        </View>
      </ScrollView>

      {/* Bouton Enregistrer fixé en bas */}
      {collections && collections.length > 0 && (
        <View className="px-4 py-4 border-t" style={{ borderColor: colors.border }}>
          <TouchableOpacity
            onPress={handleSave}
            disabled={!selectedCollectionId || isSubmitting}
            className="py-4 rounded-xl"
            style={{
              backgroundColor: !selectedCollectionId || isSubmitting ? colors.elevated : colors.primary,
            }}
          >
            <Text
              className="text-center text-base font-semibold"
              style={{
                // Desactive : le texte doit rester lisible sur le fond neutre,
                // et non rester blanc comme sur le rouge de marque.
                color: !selectedCollectionId || isSubmitting ? colors.textMuted : colors.onPrimary,
              }}
            >
              {isSubmitting ? 'Enregistrement...' : translate('common.save')}
            </Text>
          </TouchableOpacity>
        </View>
      )}
    </SafeAreaView>
  );
}
