import subprocess
print("child sleeping", flush=True)
subprocess.run(["sleep", "987"])
