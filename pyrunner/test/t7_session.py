import subprocess, sys

# This Python is not the owner of the terminal and must leave its settings alone.
subprocess.run([sys.executable, "-c", "print('child')"], start_new_session=True)
print("ok line", repr(input("type a line, it must be visible: ")))
