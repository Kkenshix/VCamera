# VCamera

Reklamsız, çevrimdışı çekim yapabilen Android kamera ve video düzenleyici. Android 10+.

- Açılışta arka kamera; Galeri düğmesinden medya ve video düzenleyici.
- Animasyonlu menüler, ekran geçişleri, çekim kontrolleri ve geçici yakınlaştırma göstergesi (1.0× için 1 saniye, diğer değerler için 3 saniye).
- Ultra geniş lens: CameraX doğal minimum zoom veya erişilebilir ayrı arka lens. Gerçek donanım oranı gösterilir; 0.5x zorlanmaz. Ayrı lens geçişi kayıt öncesinde yapılır.
- Ön/arka kamera, sürekli LED kontrolü, fotoğraf/video, geri sayım, yakınlaştırma.
- Kayıt oranı: 9:16, 1:1, 16:9, 3:4, 4:3, 4:5, 2:3, 21:9 ve tam ekran. CameraX viewport ile çıktı kırpma.
- 720p / 1080p / 4K, FPS ve sabitleme tercihleri (donanım desteğine bağlı).
- Studio: küçük resimli zaman çizelgesi, sürüklenen kırpma sınırları, bölme, parça sıralama, geri alma, döndürme/ayna, renk ayarları, oran kırpma, ses kapatma ve çıktı çözünürlüğü. Orijinal dosya korunur.
- Galeriye MediaStore üzerinden kayıt. İnternet yalnızca GitHub sürüm kontrolü ve APK güncellemesi için kullanılır.

## Flaş uyumluluğu
Arka kamera için CameraControl.enableTorch kullanılır. Ön kamera varsayılan olarak tek başına ve yüksek çözünürlük tercihiyle açılır. Flaş için önce sistem LED çağrısı denenir; desteklenen eşzamanlı kamera cihazlarında ikinci kamera üzerinden LED kontrolü kullanılır. Kayıt sırasında doğrudan LED açılamıyorsa çekimden önce ayarlardaki Ön kamera flaş uyumluluğu açılabilir. Donanım/üretici engeli varsa uygulama hata bildirir; root gerektirmez. A34 üzerinde fiziksel cihaz testi gerekli.

## Derleme
JDK 17, Gradle 8.11.1, Android SDK 36. `gradle :app:assembleDebug`.
GitHub Actions, VCAMERA_SIGNING isimli repo secret içinde saklanan kalıcı anahtarla release APK imzalar. Anahtar değişmemelidir. Eski debug imzalı sürümden geçişte bir defa kaldırıp yeniden yüklemek gerekebilir. Sonraki sürümler uygulama içinden kontrol edilir, Android kurulum onayıyla yüklenir. Kaynak lisansı ayrıca belirlenmelidir.

## Public repo güvenliği ve gizlilik
- Kaynak kod herkese açık; imzalama anahtarı yalnızca GitHub Actions repository secret olarak saklanır. Anahtarı, şifresini ve yedeklerini commit etmeyin.
- Yayın işlemi yalnızca orijinal reponun main dalında çalışır. Derleme token'ı salt okunur, yayın token'ı ayrı job'da kullanılır. Fork/PR koduna imzalama anahtarı verilmez.
- Kamera ve galeri verileri cihazda işlenir; güncelleme kontrolü yalnızca GitHub'a bağlanır. Reklam/analitik SDK yoktur.
- Yayınlanmış APK değiştirilmez; yeni güncellemelerde versionCode ve versionName artırılır ve yeni etiket kullanılır.
- Kaynak kodun herkese açık olması tek başına açık kaynak lisansı anlamına gelmez; lisans seçimi repo sahibine aittir.

## v1.6
Kavisli sürüklenebilir zoom kadranı, fotoğraf kaydırma, ekran üstüne bindirilen kamera kontrolleri ve fiziksel ultra geniş lens keşfi. Üretici tarafından üçüncü taraf uygulamalara kapatılan lensler kullanılamayabilir.

## v1.7
Kadran hareketi, simetrik kontrol yerleşimi, kamera geçiş animasyonu ve lens uyumluluğu ekranı. Galeride fotoğraf yükleme ayrı iş parçacığında yapılır.
