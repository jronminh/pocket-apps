// The python command. As the first process in the terminal it runs Python in a
// child, so that it can wait for the screen to receive the last output: the
// terminal stops reading as soon as the process it started has ended.
#include <Python.h>

#include <errno.h>
#include <poll.h>
#include <signal.h>
#include <sys/prctl.h>
#include <sys/wait.h>
#include <termios.h>
#include <unistd.h>

// Ask the terminal for its status. The answer comes after all earlier output.
static void wait_for_screen(void)
{
    struct termios mode;
    if (tcgetattr(STDIN_FILENO, &mode) != 0)
        return;
    cfmakeraw(&mode);
    tcsetattr(STDIN_FILENO, TCSAFLUSH, &mode);
    if (write(STDOUT_FILENO, "\033[5n", 4) != 4)
        return;
    struct pollfd input = {.fd = STDIN_FILENO, .events = POLLIN};
    char c = 0;
    while (c != 'n' && poll(&input, 1, 3000) > 0 && read(STDIN_FILENO, &c, 1) == 1)
        ;
}

// Reads a line for input(). Python's own version uses fgets(), which on Android
// starts again after a signal, so that Ctrl+C had no effect until Enter.
static char *read_line(FILE *in, FILE *out, const char *prompt)
{
    fflush(out);
    if (prompt)
        fputs(prompt, stderr);
    fflush(stderr);

    size_t length = 0, size = 128;
    char *line = PyMem_RawMalloc(size);
    while (line) {
        ssize_t n = read(fileno(in), line + length, 1);
        if (n < 0 && errno == EINTR) {
            // Python calls this function without holding its lock.
            PyGILState_STATE state = PyGILState_Ensure();
            int raised = PyErr_CheckSignals();
            PyGILState_Release(state);
            if (raised) {
                PyMem_RawFree(line);
                return NULL;
            }
            continue;
        }
        if (n > 0)
            length++;
        // An empty line without a newline means the end of the input.
        if (n <= 0 || line[length - 1] == '\n') {
            line[length] = 0;
            return line;
        }
        if (length + 1 == size) {
            char *larger = PyMem_RawRealloc(line, size *= 2);
            if (!larger)
                PyMem_RawFree(line);
            line = larger;
        }
    }
    PyGILState_STATE state = PyGILState_Ensure();
    PyErr_NoMemory();
    PyGILState_Release(state);
    return NULL;
}

int main(int argc, char **argv)
{
    PyOS_ReadlineFunctionPointer = read_line;
    // A script can start Python in a new session. That one does not own the terminal.
    if (getsid(0) != getpid() || tcgetpgrp(STDIN_FILENO) != getpgrp() || !isatty(STDOUT_FILENO))
        return Py_BytesMain(argc, argv);

    // Android apps ignore SIGHUP and programs inherit that. Restore it, so that
    // programs started by the script end with the terminal when it is stopped.
    signal(SIGHUP, SIG_DFL);

    pid_t child = fork();
    if (child == 0) {
        prctl(PR_SET_PDEATHSIG, SIGKILL);
        return Py_BytesMain(argc, argv);
    }
    if (child < 0) {
        perror("fork");
        return 1;
    }
    // Ctrl+C reaches both processes and is meant for Python.
    signal(SIGINT, SIG_IGN);
    signal(SIGQUIT, SIG_IGN);
    int status;
    while (waitpid(child, &status, 0) < 0)
        if (errno != EINTR)
            return 1;
    wait_for_screen();
    return WIFSIGNALED(status) ? 128 + WTERMSIG(status) : WEXITSTATUS(status);
}
