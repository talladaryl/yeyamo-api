import { useCallback, useEffect, useRef, useState } from 'react';
import { ActivityIndicator, Modal, ScrollView, Text, TouchableOpacity, View, useWindowDimensions } from 'react-native';
import { Asset } from 'expo-asset';
import { GLView, type ExpoWebGLRenderingContext } from 'expo-gl';
import type { PickedMediaAsset } from '@/features/media/media.utils';
import { traceMediaRuntime } from '@/features/media/media.runtime-trace';
import { useThemeStore } from '@/features/theme/theme.store';
import { useTypedT as useT } from '@/features/language/useT';

export type YeyamoImageFilter = 'original' | 'black-white' | 'warm' | 'cool' | 'high-contrast';

/*
 * T2c. Le LIBELLE a quitte cette constante : place hors d'un composant, il etait
 * fige a la langue de la compilation. L'identifiant reste -- c'est lui que le
 * nuanceur lit -- et le libelle se resout a l'affichage.
 */
const FILTERS: { id: YeyamoImageFilter; value: number }[] = [
  { id: 'original', value: 0 },
  { id: 'black-white', value: 1 },
  { id: 'warm', value: 2 },
  { id: 'cool', value: 3 },
  { id: 'high-contrast', value: 4 },
];

const VERTEX_SHADER = `
attribute vec2 position;
attribute vec2 texCoord;
varying vec2 uv;
void main() { gl_Position = vec4(position, 0.0, 1.0); uv = texCoord; }
`;

const FRAGMENT_SHADER = `
precision mediump float;
uniform sampler2D image;
uniform int filterMode;
varying vec2 uv;
void main() {
  vec4 pixel = texture2D(image, uv);
  vec3 color = pixel.rgb;
  if (filterMode == 1) { float gray = dot(color, vec3(0.299, 0.587, 0.114)); color = vec3(gray); }
  else if (filterMode == 2) { color = clamp(color * vec3(1.14, 1.03, 0.86), 0.0, 1.0); }
  else if (filterMode == 3) { color = clamp(color * vec3(0.88, 1.02, 1.15), 0.0, 1.0); }
  else if (filterMode == 4) { color = clamp((color - 0.5) * 1.38 + 0.5, 0.0, 1.0); }
  gl_FragColor = vec4(color, pixel.a);
}
`;

class EditorError extends Error {
  constructor(readonly key: Exclude<keyof typeof import('@/i18n/locales/fr.json').media, 'filters'>) {
    super(key);
  }
}

function shader(gl: ExpoWebGLRenderingContext, type: number, source: string) {
  const value = gl.createShader(type);
  if (!value) throw new EditorError('filterCreateFailed');
  gl.shaderSource(value, source);
  gl.compileShader(value);
  if (!gl.getShaderParameter(value, gl.COMPILE_STATUS)) throw new EditorError('filterInvalid');
  return value;
}

export function YeyamoImageFilterEditor({ asset, onConfirm, onCancel }: {
  asset: PickedMediaAsset;
  onConfirm: (asset: PickedMediaAsset) => void;
  onCancel: () => void;
}) {
  const t = useT();
  const colors = useThemeStore((state) => state.colors);
  const { width } = useWindowDimensions();
  const [filter, setFilter] = useState<YeyamoImageFilter>('original');
  const [ready, setReady] = useState(false);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<EditorError['key'] | null>(null);
  const glRef = useRef<ExpoWebGLRenderingContext | null>(null);
  const programRef = useRef<WebGLProgram | null>(null);

  const render = useCallback((selected: YeyamoImageFilter) => {
    const gl = glRef.current;
    const program = programRef.current;
    if (!gl || !program) return;
    gl.useProgram(program);
    gl.uniform1i(gl.getUniformLocation(program, 'filterMode'), FILTERS.find((item) => item.id === selected)?.value ?? 0);
    gl.drawArrays(gl.TRIANGLE_STRIP, 0, 4);
    gl.endFrameEXP();
  }, []);

  useEffect(() => render(filter), [filter, render]);

  const initialize = async (gl: ExpoWebGLRenderingContext) => {
    try {
      const program = gl.createProgram();
      if (!program) throw new EditorError('editorPrepareFailed');
      gl.attachShader(program, shader(gl, gl.VERTEX_SHADER, VERTEX_SHADER));
      gl.attachShader(program, shader(gl, gl.FRAGMENT_SHADER, FRAGMENT_SHADER));
      gl.linkProgram(program);
      if (!gl.getProgramParameter(program, gl.LINK_STATUS)) throw new EditorError('editorUnavailable');
      gl.useProgram(program);

      const positions = gl.createBuffer();
      gl.bindBuffer(gl.ARRAY_BUFFER, positions);
      gl.bufferData(gl.ARRAY_BUFFER, new Float32Array([-1, -1, 1, -1, -1, 1, 1, 1]), gl.STATIC_DRAW);
      const position = gl.getAttribLocation(program, 'position');
      gl.enableVertexAttribArray(position);
      gl.vertexAttribPointer(position, 2, gl.FLOAT, false, 0, 0);

      const coordinates = gl.createBuffer();
      gl.bindBuffer(gl.ARRAY_BUFFER, coordinates);
      gl.bufferData(gl.ARRAY_BUFFER, new Float32Array([0, 1, 1, 1, 0, 0, 1, 0]), gl.STATIC_DRAW);
      const texCoord = gl.getAttribLocation(program, 'texCoord');
      gl.enableVertexAttribArray(texCoord);
      gl.vertexAttribPointer(texCoord, 2, gl.FLOAT, false, 0, 0);

      const texture = gl.createTexture();
      gl.bindTexture(gl.TEXTURE_2D, texture);
      gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.LINEAR);
      gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.LINEAR);
      gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_S, gl.CLAMP_TO_EDGE);
      gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE);
      const image = Asset.fromURI(asset.uri);
      await image.downloadAsync();
      gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, gl.RGBA, gl.UNSIGNED_BYTE, image as unknown as TexImageSource);
      gl.uniform1i(gl.getUniformLocation(program, 'image'), 0);
      glRef.current = gl;
      programRef.current = program;
      setReady(true);
      render(filter);
    } catch (caught) {
      setError(caught instanceof EditorError ? caught.key : 'editorCannotLoad');
    }
  };

  const confirm = async () => {
    if (saving) return;
    /**
     * CP 2.2. La photo d'origine n'a besoin d'AUCUN contexte graphique.
     *
     * <p>Ce test etait place APRES la garde `if (!gl || !ready) return;`. Quand
     * le contexte WebGL ne s'ouvrait pas -- un appareil sans l'extension
     * attendue, une image que `Asset` n'arrive pas a charger --, « Confirmer »
     * restait desactive et ne faisait rien : la seule issue etait « Annuler », et
     * la photo choisie etait perdue sans que rien ne dise pourquoi. C'est ce qui
     * laissait l'ecran de creation sans apercu apres avoir choisi une photo.</p>
     */
    if (filter === 'original') { onConfirm(asset); return; }
    const gl = glRef.current;
    if (!gl || !ready) return;
    setSaving(true);
    try {
      render(filter);
      const snapshot = await GLView.takeSnapshotAsync(gl, { format: 'jpeg', compress: 0.92, flip: false });
      if (typeof snapshot.uri !== 'string') throw new EditorError('filterExportFailed');
      traceMediaRuntime('MEDIA_FILTER_EXPORTED', { flow: 'image-editor', filter, sourceMimeType: asset.mimeType ?? 'unknown', targetMimeType: 'image/jpeg' });
      onConfirm({ ...asset, uri: snapshot.uri, mimeType: 'image/jpeg', fileName: `yeyamo-${filter}.jpg`, width: snapshot.width, height: snapshot.height, fileSize: null });
    } catch (caught) {
      setError(caught instanceof EditorError ? caught.key : 'filterSaveFailed');
    } finally {
      setSaving(false);
    }
  };

  const previewWidth = Math.min(width - 32, 520);
  const ratio = asset.width > 0 && asset.height > 0 ? asset.height / asset.width : 1;
  const previewHeight = Math.min(460, Math.max(240, previewWidth * ratio));
  return <Modal visible transparent animationType="fade" onRequestClose={onCancel} statusBarTranslucent><View className="flex-1 items-center justify-center px-4" style={{ backgroundColor: colors.overlay }}>
    <View className="w-full overflow-hidden rounded-3xl border p-4" style={{ maxWidth: 560, backgroundColor: colors.background, borderColor: colors.border }}>
      <Text className="text-xl font-extrabold" style={{ color: colors.text }}>{t('media.adjustPhoto')}</Text>
      <Text className="mb-3 mt-1 text-sm" style={{ color: colors.textSecondary }}>{t('media.filterAppliedNotice')}</Text>
      <View className="items-center overflow-hidden rounded-2xl" style={{ backgroundColor: colors.elevated }}>
        <GLView style={{ width: previewWidth, height: previewHeight }} onContextCreate={(gl) => void initialize(gl)} />
        {!ready && !error ? <ActivityIndicator className="absolute inset-0" color={colors.primary} /> : null}
      </View>
      <ScrollView horizontal showsHorizontalScrollIndicator={false} contentContainerStyle={{ gap: 8, paddingVertical: 14 }}>
        {FILTERS.map((item) => <TouchableOpacity key={item.id} onPress={() => setFilter(item.id)} className="rounded-full border px-4 py-2" style={{ borderColor: filter === item.id ? colors.primary : colors.border, backgroundColor: filter === item.id ? colors.accentSoft : colors.surface }} accessibilityState={{ selected: filter === item.id }}><Text className="text-sm font-semibold" style={{ color: colors.text }}>{t(`media.filters.${item.id}`)}</Text></TouchableOpacity>)}
      </ScrollView>
      {error ? <View className="mb-3">
        <Text className="text-sm" style={{ color: colors.primary }}>{t(`media.${error}`)}</Text>
        {/* CP 2.2. Une issue, et pas seulement un constat : la photo choisie
            part telle quelle plutot que d'etre perdue. */}
        <TouchableOpacity onPress={() => onConfirm(asset)} className="mt-2 min-h-9 self-start justify-center rounded-xl px-3 py-2" style={{ backgroundColor: colors.primary }} accessibilityRole="button" accessibilityLabel={t('media.useWithoutFilter')}>
          <Text className="text-xs font-bold text-white">{t('media.useWithoutFilter')}</Text>
        </TouchableOpacity>
      </View> : null}
      <View className="flex-row gap-3"><TouchableOpacity onPress={onCancel} className="flex-1 items-center rounded-xl border py-3" style={{ borderColor: colors.border }}><Text className="font-bold" style={{ color: colors.text }}>{t('common.cancel')}</Text></TouchableOpacity><TouchableOpacity onPress={() => void confirm()} disabled={(!ready && filter !== 'original') || saving} className="flex-1 items-center rounded-xl py-3" style={{ backgroundColor: colors.primary, opacity: (!ready && filter !== 'original') || saving ? 0.5 : 1 }}><Text className="font-bold text-white">{saving ? t('media.exporting') : t('media.confirm')}</Text></TouchableOpacity></View>
    </View>
  </View></Modal>;
}
