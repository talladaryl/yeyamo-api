import { useCallback, useState } from 'react';
import * as Location from 'expo-location';
import { Linking } from 'react-native';
export interface CurrentLocation{latitude:number;longitude:number;accuracy:number|null}
export function useLocation(){const[location,setLocation]=useState<CurrentLocation|null>(null);const[isLoading,setIsLoading]=useState(false);const[error,setError]=useState<string|null>(null);const[permissionStatus,setPermissionStatus]=useState<Location.PermissionStatus|null>(null);const[settingsRequired,setSettingsRequired]=useState(false);const requestLocation=useCallback(async()=>{setIsLoading(true);setError(null);setSettingsRequired(false);try{let permission=await Location.getForegroundPermissionsAsync();if(!permission.canAskAgain&&permission.status!==Location.PermissionStatus.GRANTED){setPermissionStatus(permission.status);setSettingsRequired(true);setError('Autorisation de localisation refusée. Activez-la dans les réglages.');return null;}if(permission.status!==Location.PermissionStatus.GRANTED)permission=await Location.requestForegroundPermissionsAsync();setPermissionStatus(permission.status);if(permission.status!==Location.PermissionStatus.GRANTED){setError('Autorisation de localisation refusée.');return null;}const current=await Promise.race([Location.getCurrentPositionAsync({accuracy:Location.Accuracy.Balanced}),new Promise<never>((_,reject)=>setTimeout(()=>reject(new Error('Location timeout')),12_000))]);const result={latitude:current.coords.latitude,longitude:current.coords.longitude,accuracy:current.coords.accuracy};setLocation(result);return result;}catch{setError('Position indisponible. Réessayez dans quelques instants.');return null;}finally{setIsLoading(false);}},[]);return{location,isLoading,loading:isLoading,error,permissionStatus,requestLocation,refresh:requestLocation,settingsRequired,openSettings};}

/**
 * Ouvre les reglages systeme de l'application (R2 lot B).
 *
 * <p>Quand `canAskAgain` est faux, l'autorisation a ete refusee definitivement :
 * `requestForegroundPermissionsAsync` ne presentera plus jamais de boite de dialogue, et
 * un bouton « Reessayer » ne fait donc rien du tout. La seule issue est le reglage
 * systeme.</p>
 *
 * <p>Le message disait deja « Activez-la dans les reglages » sans donner le moyen d'y
 * aller : il faut traverser quatre ecrans d'Android pour trouver la page. C'est
 * exactement ce que `Linking.openSettings()` evite, et `IdentityDocumentStep.tsx:172`
 * l'employait deja -- ce hook etait le seul endroit a ne pas le faire.</p>
 */
function openSettings(): void {
  void Linking.openSettings();
}
