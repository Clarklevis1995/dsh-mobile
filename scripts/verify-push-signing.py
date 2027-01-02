"""核对导出并重签名后的主应用。不能用源文件里的 entitlement 代替。"""
import argparse
import plistlib
import subprocess
from pathlib import Path


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("environment", choices=("sandbox", "production"))
    parser.add_argument("app", type=Path, help="导出 IPA 中的 Payload/DshMobile.app 或已签名的真机 .app")
    args = parser.parse_args()
    info = plistlib.loads((args.app / "Info.plist").read_bytes())
    subprocess.run(["codesign", "--verify", "--strict", str(args.app)], check=True)
    signed = plistlib.loads(subprocess.check_output(
        ["codesign", "-d", "--entitlements", "-", "--xml", str(args.app)]
    ))
    production = args.environment == "production"
    expected = "production" if production else "development"
    for name in ("aps-environment", "com.apple.developer.devicecheck.appattest-environment"):
        if signed.get(name) != expected:
            parser.error(f"{name} 缺失或不匹配，预期 {expected}")
    bundle = info["CFBundleIdentifier"]
    if (bundle == "com.lichaofan.dshmobile") != production:
        parser.error("Bundle ID 与目标推送环境不匹配")
    if not signed.get("application-identifier", "").endswith("." + bundle):
        parser.error("签名中的应用标识与 Bundle ID 不匹配")
    if production and signed.get("get-task-allow"):
        parser.error("正式包仍允许调试")
    print(f"{bundle} 的 APNs 和 App Attest 签名符合 {args.environment} 配置")


if __name__ == "__main__":
    main()
