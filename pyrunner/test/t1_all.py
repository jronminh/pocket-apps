import os, sys, ssl, sqlite3, ctypes, zlib, hashlib, subprocess, urllib.request
from ban_be import chao
print("\x1b[31mRED\x1b[0m \x1b[32mGREEN\x1b[0m tiếng Việt")
print("python", sys.version.split()[0], "tty", sys.stdout.isatty())
print("exe", bool(sys.executable), "cwd", os.getcwd())
print("file", __file__)
name = input("name? ")
print(chao(name))
with open("ketqua.txt", "w") as f:
    f.write(chao(name) + "\n")
print("wrote", os.path.abspath("ketqua.txt"))
print("sqlite", sqlite3.connect(":memory:").execute("select 40+2").fetchone()[0])
print("child", subprocess.run([sys.executable, "-c", "print(6*7)"], capture_output=True, text=True).stdout.strip())
print("ls", subprocess.run(["ls", "/system/bin/sh"], capture_output=True, text=True).stdout.strip())
with urllib.request.urlopen("https://www.python.org/", timeout=20) as r:
    print("https", r.status, len(r.read()) > 1000)
try:
    urllib.request.urlopen("https://self-signed.badssl.com/", timeout=20)
    print("BAD: self-signed accepted")
except Exception as e:
    # Any other error is the network: badssl.com sometimes resets the connection.
    print("self-signed refused:", "CERTIFICATE_VERIFY_FAILED" in str(e) or e)
print("ALL DONE")
