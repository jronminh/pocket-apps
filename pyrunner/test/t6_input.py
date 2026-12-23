import signal, threading, time

try:
    input("press ^C: ")
except KeyboardInterrupt:
    print("\nok interrupted")
try:
    input("press Ctrl+D: ")
except EOFError:
    print("\nok end of input")
hits = []
signal.signal(signal.SIGALRM, lambda *_: hits.append(1))
signal.alarm(1)
ticks = []
threading.Thread(target=lambda: [(ticks.append(1), time.sleep(0.1)) for _ in range(10)], daemon=True).start()
line = input("wait, then type a line: ")
print("ok line", repr(line), "alarm", len(hits), "thread", len(ticks))
