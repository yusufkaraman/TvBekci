# TV Bekçi

Android TV'nin Wi-Fi bağlantısını izleyip koptuğunda kendi kendine onaran, aynı zamanda telefonu tarayıcı üzerinden kumandaya çeviren küçük bir uygulama. Telefona bir şey kurmak gerekmez. Harici kütüphane kullanmaz, APK yaklaşık 54 KB'tır.

![TV ekranı](docs/tv-ekrani.png)

> **Durum:** Sürüm 1.4. Gerçek bir TV'de henüz denenmedi. TV görseli koddaki ölçülerle yapılmış çizimdir, telefon görselleri test verisiyle alınmıştır.

## Özellikler

- **Wi-Fi bekçisi:** Bağlantıyı düzenli kontrol eder, koptuğunda kademeli olarak onarır. Sorun modem veya internet sağlayıcısındaysa bunu ayırt eder, Wi-Fi'ı boşuna kapatıp açmaz.
- **Ağ kilidi:** TV'yi seçtiğin kayıtlı ağa bağlı tutar.
- **Telefondan kumanda:** Yön tuşları, ses, oynatma, güç, kaynak, Ambilight ve TV'ye yazı gönderme.
- **Uygulamalar:** TV'deki uygulamaları telefondan açma, kumandaya kısayol ekleme ve sıralama.
- **APK kurma:** Telefondaki bir APK'yı TV'ye gönderip kurma (en fazla 400 MB).
- **Temizlik:** Uygulamaları RAM kullanımıyla listeleme, durdurma, kapatma ve geri açma. TV için gerekli paketler listede çıkmaz.
- **Teşhis:** Canlı log, log indirme, TV ekran görüntüsü ve ADB kabuğu.

![Telefon arayüzü](docs/telefon-ekranlari.png)

<details>
<summary>Kısayol düzenleme ekranı</summary>

![Kısayol düzenleme](docs/kisayol-duzenleme.png)

</details>

## Gereksinimler

- Android 5.0 (API 21) veya üzeri bir TV
- TV ile aynı ağda, tarayıcısı olan bir telefon
- TV'de 5555 portunda dinleyen ADB. APK kurma, temizlik, ekran görüntüsü, yazı gönderme ve kabuk bunu kullanır; Wi-Fi bekçisi ADB olmadan da çalışır.

Tuşlar önce Philips JointSpace API'siyle (port 1925), olmazsa ADB ile gönderilir. Ambilight tuşu yalnızca Philips API'siyle çalışır.

## Kurulum

1. APK'yı [derle](#derleme), sonra USB bellekle veya şu komutla kur:
   ```bash
   adb install -r TvBekci.apk
   ```
2. TV'de geliştirici seçeneklerinden USB hata ayıklamayı aç. Uygulamada **ADB'ye bağlan**'a bas ve çıkan izin penceresini onayla.
3. TV ekranındaki QR kodu telefonunla okut. İstersen adresi elle açıp PIN'i de girebilirsin.

Bekçi, TV açıldığında kendiliğinden başlar.

## Onarım nasıl çalışır?

| Art arda başarısız kontrol | Yapılan işlem |
| --- | --- |
| 2 | Ağla yeniden ilişkilendirme (`reassociate`) |
| 4 | Bağlantıyı kesip yeniden bağlanma (`reconnect`) |
| 6 | Wi-Fi'ı kapatıp açma |
| Sonrası | 1, 2, 5 ve 10 dakika arayla kapatıp açmayı tekrarlama |

Bir ağ kilitliyse, bağlantı yokken o ağa 10-30 saniyede bir yeniden bağlanmayı dener.

## Derleme

Gradle gerekmez. Ubuntu'da:

```bash
sudo apt install aapt apksigner zipalign dalvik-exchange libandroid-23-java openjdk-17-jdk-headless
./build.sh
```

Çıktı `TvBekci.apk` dosyasıdır. Yollar farklıysa `ANDROID_JAR` ve `JAVAC` ortam değişkenleriyle değiştirilebilir.

**İmza anahtarı:** `key.jks` repoda yoktur; bulunamazsa script yenisini üretir. Kurulu uygulamayı güncellemek için aynı anahtarla imzalamak gerekir, yoksa önce uygulamayı kaldırman gerekir. Anahtarını yedekle ve repoya ekleme.

## Test

Testler sahte bir ADB sunucusu ve sahte Philips API'siyle Linux'ta çalışır. `python3-cryptography` gerekir.

```bash
mkdir -p /tmp/t/d
javac -encoding UTF-8 -d /tmp/t src/com/yusuf/tvbekci/{L,Policy,Adb,Keys,Web,Qr,Clean}.java $(find test -name '*.java')
python3 test/fake.py &
java -cp /tmp/t com.yusuf.tvbekci.Harness /tmp/t/d
```

## Kod yapısı

| Dosya | Görevi |
| --- | --- |
| `WatchService` | İzleme döngüsü, onarım, ağ kilidi, API uçları |
| `Policy` | Hangi onarımın ne zaman yapılacağı |
| `Adb` | ADB istemcisi: RSA kimlik doğrulama, kabuk, dosya aktarımı |
| `Keys` | Tuş gönderimi |
| `Web`, `assets/index.html` | HTTP sunucusu ve telefon arayüzü |
| `Apps`, `Clean` | Uygulama listesi, APK kurma, temizlik |
| `MainActivity`, `Qr` | TV ekranı ve QR üretici |
| `BootReceiver` | Açılışta başlatma |
| `L` | Bellek ve dosya logu |

## Güvenlik

Telefon arayüzü **şifresiz HTTP** kullanır ve 6 haneli PIN ile korunur. 5 yanlış denemeden sonra 1 dakika kilitlenir, yerel ağ dışındaki adresleri reddeder. PIN'i bilen biri TV'de ADB komutu çalıştırabilir; bu yüzden yalnızca güvendiğin ev ağında kullan ve 8080 portunu internete açma.
