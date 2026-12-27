# Özel kaplama skinleri

OneMEmu'da özel skinler, mevcut OneMEmu konsol skinlerinin üzerine bindirilen şeffaf overlay paketleridir. Base skin'in ekran, D-pad ve düğme geometrisi kullanılır; özel skin tam bir kontrol layout'u değiştirmez.

## Kolay oluşturma

**Ayarlar → Kontroller → Özel kaplama skinleri → Görselden skin oluştur** seçeneğiyle gallery’den PNG, WebP veya JPEG seçebilirsin. Uygulama görseli otomatik olarak PNG’ye çevirir, paketi oluşturur ve skin’i seçili hale getirir; ZIP veya JSON oluşturman gerekmez. PNG boyutu 8 MB sınırını aşarsa görsel otomatik olarak küçültülür. Şeffaf overlay için PNG veya WebP kullanmanı öneririz; şeffaf olmayan görsellerde oyun ekranı dışındaki alanlar kaplanır.

## Paket biçimi

Paket tek bir `.onememu-skin` (ZIP) dosyasıdır:

```text
skin.json
overlay.png              # PNG veya WebP
portrait.png             # opsiyonel dikey varyant
landscape.png            # opsiyonel yatay varyant
```

`skin.json` örneği:

```json
{
  "format": 1,
  "name": "Örnek SNES Overlay",
  "author": "OneMEmu",
  "overlay": "overlay.png",
  "portrait": "portrait.png",
  "landscape": "landscape.png"
}
```

`overlay` alanı opsiyoneldir ve yazılmazsa `overlay.png` kullanılır; geçerli bir varsayılan overlay görseli yine de paket içinde bulunmalıdır. `portrait` ve `landscape` opsiyoneldir; alan belirtilmemişse veya dosya eksik/bozuksa o yön için varsayılan overlay kullanılır. PNG ve WebP desteklenir.

## Overlay oranları

En iyi hizalama için:

- Dikey: **576×1024**
- Yatay: **1024×576**
- Alternatif olarak base skin ile aynı en/boy oranı

Farklı oranlarda görseller ortalanıp ölçeklenir; ekran deliği ve düğme bölgeleri base skin geometrisiyle tam örtüşmeyebilir. Tek bir görselden otomatik skin oluştururken en iyi sonuç için yukarıdaki oranlarda şeffaf PNG kullan.

## Oluşturma ve paylaşım

```bash
python3 scripts/skin_pack.py extras/skins/onememu-snes /tmp/onememu-snes.onememu-skin
```

Kullanıcı paketi **Ayarlar → Kontroller → Özel kaplama skinleri** bölümünden içe aktarabilir. Skinler uygulamanın özel depolamasında UUID ile saklanır; bu sayede aynı isimli paketlerin çakışması önlenir. Paylaş butonu ZIP'i `ACTION_SEND` ile başka bir uygulamaya verir; sunucu gerekmez.

## Güvenlik sınırları

- Kök dizindeki `skin.json`, PNG ve WebP dosyaları kabul edilir; tek bir üst klasörün içine paketlenmiş ZIP'ler de desteklenir.
- Zip Slip, mutlak yol, backslash ve `..` yol geçişi girişleri reddedilir.
- En fazla 32 giriş, dosya başına 8 MB, paket başına 32 MB.
- Görsel boyutları en fazla 2048×2048 ve 4 milyon piksel (`scripts/skin_pack.py` de aynı sınırları kontrol eder).
- Overlay render sırasında bellek tasarrufu için en fazla 1280 boyut ve 2 milyon piksele indirilir.
- Bozuk JSON, eksik varsayılan overlay veya geçersiz görsel paketleri reddedilir; eksik opsiyonel varyantlar varsayılan overlay'e düşer.

OneMEmu'nun built-in spec'leri sabit kalır; overlay modelinde built-in template export'u uygulanmaz. Özel screen/dpad/buttons geometrisi bu sürümün kapsamı dışındadır.
