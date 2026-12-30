sed -i 's|http://android.com|http://android.com|g' ~/hcw-android-app/app/src/main/AndroidManifest.xml

sudo apt-get update -qq && sudo apt-get install -y -qq gradle openjdk-17-jdk
export ANDROID_HOME=~/android-sdk
export PATH=$PATH:$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/platform-tools

cd ~/hcw-android-app
gradle assembleDebug

cp app/build/outputs/apk/debug/app-debug.apk ~/hcw-miner.apk
echo "SUCCESS_APK_READY!"
