<p align="center"><img src="../app/src/main/res/drawable-xhdpi/hikwall_banner.png" width="200" alt="HikWall TV"></p>

<h1 align="center">HikWall TV</h1>

<p align="center"><strong>HikWall TV は Hikvision のネイティブ SDK を使い、Android TV でカメラのライブ映像と録画をリモコンで視聴できるアプリです。</strong></p>

<p align="center">
  <img src="https://img.shields.io/badge/Android_TV-10%2B-367D49" alt="Android TV 10+">
  <img src="https://img.shields.io/badge/ARM-armeabi--v7a-366695" alt="armeabi-v7a">
  <img src="https://img.shields.io/badge/i18n-17-7355A4" alt="17">
  <a href="../LICENSE"><img src="https://img.shields.io/badge/License-0BSD-AD7215" alt="0BSD"></a>
</p>

<p align="center"><a href="../README.md">English</a> · <a href="uk.md">Українська</a> · <a href="ar.md">العربية الفصحى</a> · <a href="ar-EG.md">مصري</a> · <a href="bn.md">বাংলা</a> · <a href="de.md">Deutsch</a> · <a href="es.md">Español</a> · <a href="fr.md">Français</a> · <a href="hi.md">हिन्दी</a> · <a href="id.md">Bahasa Indonesia</a> · <strong>日本語</strong> · <a href="mr.md">मराठी</a> · <a href="pcm.md">Naijá Pidgin</a> · <a href="pl.md">Polski</a> · <a href="pt.md">Português</a> · <a href="ur.md">اردو</a> · <a href="zh.md">简体中文</a></p>

<p align="center">
  <a href="https://github.com/SerPalych/HikWallTV/releases/latest/download/HikWallTV.apk"><img src="https://img.shields.io/badge/APK%20%E3%82%92%E3%83%80%E3%82%A6%E3%83%B3%E3%83%AD%E3%83%BC%E3%83%89-236BC1?style=for-the-badge" alt="APK をダウンロード"></a>
  <a href="#setup"><img src="https://img.shields.io/badge/%E3%82%A4%E3%83%B3%E3%82%B9%E3%83%88%E3%83%BC%E3%83%AB-465366?style=for-the-badge" alt="インストール"></a>
</p>

<a id="setup"></a>

[リリースページ](https://github.com/SerPalych/HikWallTV/releases)から APK をダウンロードし、テレビのファイルマネージャーで開きます。32 ビット ARM アプリ対応の Android TV 10 以降が必要です。上書き更新すると登録済みのデバイスやフォルダーを引き継げます。

初回起動時に言語を選ぶか、**テレビの言語に合わせる**を選択します。対応する言語がない場合は英語で表示されます。後から**メニュー → 設定 → 言語**で変更できます。

メニューでデバイスを検索し、カメラまたはレコーダーを選んで機器の認証情報を入力します。レコーダーのチャンネルは専用フォルダーに取り込まれます。遠隔地のレコーダーは IPv4 アドレスまたはドメイン名と SDK ポート（通常は 8000）で手動登録できます。

サイドバーで表示するカメラを選びます。カメラ上で **OK** を長押しするとストリームや音声の変更、録画再生ができます。カレンダーとタイムラインから録画を探し、複数カメラを同期再生できます。保存したパスワードはテレビ上で暗号化されます。

ライブ表示中または録画再生中にカメラ上で **OK** を長押しし、**全画面表示**を選びます。戻るボタンで元の表示に戻れます。
