#define _GNU_SOURCE
#include <errno.h>
#include <fcntl.h>
#include <poll.h>
#include <signal.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/ioctl.h>
#include <sys/types.h>
#include <sys/wait.h>
#include <termios.h>
#include <unistd.h>

static const char resizePrefix[] = "\x1b]9rocli-resize;";

static void marker(const char *text) {
    fprintf(stderr, "tahap: %s\n", text);
    fflush(stderr);
}

static void markerFdWrite(int fd, const char *text) {
    if (fd < 0) return;
    size_t length = strlen(text);
    ssize_t ignored = write(fd, text, length);
    (void)ignored;
}

static void markerErrno(const char *text, int errorNumber) {
    fprintf(stderr, "tahap: %s, errno %d (%s)\n", text, errorNumber, strerror(errorNumber));
    fflush(stderr);
}
static const int resizePrefixLen = 16;

struct Buffer {
    unsigned char *data;
    size_t length;
    size_t capacity;
    size_t offset;
};

static int bufferAppend(struct Buffer *buffer, const unsigned char *data, size_t length) {
    if (buffer->offset > 0) {
        memmove(buffer->data, buffer->data + buffer->offset, buffer->length - buffer->offset);
        buffer->length -= buffer->offset;
        buffer->offset = 0;
    }
    if (buffer->length + length > buffer->capacity) {
        size_t capacity = buffer->capacity == 0 ? 8192 : buffer->capacity;
        while (capacity < buffer->length + length) capacity *= 2;
        unsigned char *next = realloc(buffer->data, capacity);
        if (next == NULL) return -1;
        buffer->data = next;
        buffer->capacity = capacity;
    }
    memcpy(buffer->data + buffer->length, data, length);
    buffer->length += length;
    return 0;
}

static int writeSome(int fd, struct Buffer *buffer) {
    if (buffer->offset >= buffer->length) return 0;
    ssize_t written = write(fd, buffer->data + buffer->offset, buffer->length - buffer->offset);
    if (written > 0) {
        buffer->offset += (size_t)written;
        if (buffer->offset >= buffer->length) {
            buffer->offset = 0;
            buffer->length = 0;
        }
        return 0;
    }
    if (written < 0 && (errno == EAGAIN || errno == EWOULDBLOCK || errno == EINTR)) return 0;
    return -1;
}

static void setNonBlocking(int fd) {
    int flags = fcntl(fd, F_GETFL, 0);
    if (flags >= 0) fcntl(fd, F_SETFL, flags | O_NONBLOCK);
}

static void applyResize(int master, const unsigned char *data, size_t length) {
    char text[64];
    if (length >= sizeof(text)) return;
    memcpy(text, data, length);
    text[length] = '\0';
    int rows = 0;
    int cols = 0;
    if (sscanf(text, "%d;%d", &rows, &cols) != 2) return;
    if (rows < 1 || rows > 1000 || cols < 1 || cols > 1000) return;
    struct winsize size;
    memset(&size, 0, sizeof(size));
    size.ws_row = (unsigned short)rows;
    size.ws_col = (unsigned short)cols;
    ioctl(master, TIOCSWINSZ, &size);
}

struct InputFilter {
    int matched;
    int inResize;
    unsigned char resizeData[64];
    size_t resizeLength;
};

static int filterInput(struct InputFilter *filter, const unsigned char *data, size_t length,
                       struct Buffer *out, int master) {
    for (size_t i = 0; i < length; i++) {
        unsigned char byte = data[i];
        if (filter->inResize) {
            if (byte == 0x07) {
                applyResize(master, filter->resizeData, filter->resizeLength);
                filter->inResize = 0;
                filter->resizeLength = 0;
            } else if (filter->resizeLength < sizeof(filter->resizeData)) {
                filter->resizeData[filter->resizeLength++] = byte;
            } else {
                filter->inResize = 0;
                filter->resizeLength = 0;
            }
            continue;
        }
        if (byte == (unsigned char)resizePrefix[filter->matched]) {
            filter->matched++;
            if (filter->matched == resizePrefixLen) {
                filter->matched = 0;
                filter->inResize = 1;
                filter->resizeLength = 0;
            }
            continue;
        }
        if (filter->matched > 0) {
            if (bufferAppend(out, (const unsigned char *)resizePrefix, (size_t)filter->matched) < 0) return -1;
            filter->matched = 0;
            if (byte == (unsigned char)resizePrefix[0]) {
                filter->matched = 1;
                continue;
            }
        }
        if (bufferAppend(out, &byte, 1) < 0) return -1;
    }
    return 0;
}

int main(int argc, char **argv) {
    if (argc < 5 || strcmp(argv[3], "--") != 0) {
        fprintf(stderr, "usage: ptyhelper <cols> <rows> -- <command> [args...]\n");
        return 2;
    }
    int cols = atoi(argv[1]);
    int rows = atoi(argv[2]);
    if (cols < 1 || cols > 1000 || rows < 1 || rows > 1000) {
        fprintf(stderr, "ptyhelper: ukuran terminal tidak valid\n");
        return 2;
    }
    signal(SIGPIPE, SIG_IGN);
    marker("helper mulai");
    int master = posix_openpt(O_RDWR | O_NOCTTY);
    if (master < 0) {
        markerErrno("posix_openpt gagal", errno);
        return 1;
    }
    marker("ptmx terbuka");
    if (grantpt(master) < 0) {
        markerErrno("grantpt gagal, dilanjutkan tanpa grantpt", errno);
    }
    if (unlockpt(master) < 0) {
        markerErrno("unlockpt gagal", errno);
        return 1;
    }
    char *slaveName = ptsname(master);
    if (slaveName == NULL) {
        markerErrno("ptsname gagal", errno);
        return 1;
    }
    fprintf(stderr, "tahap: slave PTY %s\n", slaveName);
    fflush(stderr);
    struct winsize size;
    memset(&size, 0, sizeof(size));
    size.ws_row = (unsigned short)rows;
    size.ws_col = (unsigned short)cols;
    ioctl(master, TIOCSWINSZ, &size);
    pid_t child = fork();
    if (child < 0) {
        markerErrno("fork gagal", errno);
        return 1;
    }
    if (child == 0) {
        int markerFd = dup(STDERR_FILENO);
        close(master);
        if (setsid() < 0) {
            markerFdWrite(markerFd, "tahap: setsid anak gagal\n");
            _exit(126);
        }
        int slave = open(slaveName, O_RDWR);
        if (slave < 0) {
            char text[160];
            int length = snprintf(text, sizeof(text),
                                  "tahap: buka slave PTY gagal, errno %d (%s)\n",
                                  errno, strerror(errno));
            if (length > 0 && markerFd >= 0) {
                ssize_t ignored = write(markerFd, text, (size_t)length);
                (void)ignored;
            }
            _exit(126);
        }
        ioctl(slave, TIOCSCTTY, 0);
        struct termios tio;
        if (tcgetattr(slave, &tio) == 0) {
            tio.c_iflag |= ICRNL;
            tio.c_oflag |= OPOST | ONLCR;
            tio.c_lflag |= ICANON | ECHO | ISIG | IEXTEN;
            tcsetattr(slave, TCSANOW, &tio);
        }
        dup2(slave, STDIN_FILENO);
        dup2(slave, STDOUT_FILENO);
        dup2(slave, STDERR_FILENO);
        if (slave > STDERR_FILENO) close(slave);
        markerFdWrite(markerFd, "tahap: sebelum exec anak\n");
        execvp(argv[4], &argv[4]);
        int execErrno = errno;
        if (markerFd >= 0) {
            char text[160];
            int length = snprintf(text, sizeof(text),
                                  "tahap: exec anak gagal, errno %d (%s)\n",
                                  execErrno, strerror(execErrno));
            if (length > 0) {
                ssize_t ignored = write(markerFd, text, (size_t)length);
                (void)ignored;
            }
        }
        _exit(127);
    }
    fprintf(stderr, "tahap: fork selesai, pid anak %ld\n", (long)child);
    fflush(stderr);
    setNonBlocking(STDIN_FILENO);
    setNonBlocking(STDOUT_FILENO);
    setNonBlocking(master);
    struct Buffer toChild = {0};
    struct Buffer toApp = {0};
    struct InputFilter filter = {0};
    int stdinOpen = 1;
    int masterOpen = 1;
    int childStatus = 0;
    int childDone = 0;
    unsigned char chunk[8192];
    while (!childDone || toApp.offset < toApp.length) {
        struct pollfd fds[3];
        int count = 0;
        int stdinIndex = -1;
        int masterIndex = -1;
        int stdoutIndex = -1;
        if (stdinOpen && !childDone) {
            stdinIndex = count;
            fds[count].fd = STDIN_FILENO;
            fds[count].events = POLLIN;
            fds[count].revents = 0;
            count++;
        }
        if (masterOpen) {
            masterIndex = count;
            fds[count].fd = master;
            fds[count].events = POLLIN | (toChild.offset < toChild.length ? POLLOUT : 0);
            fds[count].revents = 0;
            count++;
        }
        if (toApp.offset < toApp.length) {
            stdoutIndex = count;
            fds[count].fd = STDOUT_FILENO;
            fds[count].events = POLLOUT;
            fds[count].revents = 0;
            count++;
        }
        if (count == 0) break;
        int ready = poll(fds, (nfds_t)count, 200);
        if (ready < 0 && errno != EINTR) break;
        if (ready > 0) {
            if (stdinIndex >= 0 && (fds[stdinIndex].revents & (POLLIN | POLLHUP | POLLERR))) {
                ssize_t got = read(STDIN_FILENO, chunk, sizeof(chunk));
                if (got > 0) {
                    if (filterInput(&filter, chunk, (size_t)got, &toChild, master) < 0) break;
                } else if (got == 0 || (errno != EAGAIN && errno != EWOULDBLOCK && errno != EINTR)) {
                    stdinOpen = 0;
                    if (!childDone) kill(child, SIGHUP);
                }
            }
            if (masterIndex >= 0 && (fds[masterIndex].revents & POLLOUT)) {
                if (writeSome(master, &toChild) < 0) {
                    masterOpen = 0;
                }
            }
            if (masterIndex >= 0 && masterOpen && (fds[masterIndex].revents & (POLLIN | POLLHUP | POLLERR))) {
                ssize_t got = read(master, chunk, sizeof(chunk));
                if (got > 0) {
                    if (bufferAppend(&toApp, chunk, (size_t)got) < 0) break;
                } else if (got == 0 || (errno != EAGAIN && errno != EWOULDBLOCK && errno != EINTR)) {
                    masterOpen = 0;
                }
            }
            if (stdoutIndex >= 0 && (fds[stdoutIndex].revents & POLLOUT)) {
                if (writeSome(STDOUT_FILENO, &toApp) < 0) break;
            }
        }
        if (toApp.offset < toApp.length) writeSome(STDOUT_FILENO, &toApp);
        if (masterOpen && toChild.offset < toChild.length) writeSome(master, &toChild);
        if (!childDone) {
            pid_t done = waitpid(child, &childStatus, WNOHANG);
            if (done == child) {
                childDone = 1;
                if (masterOpen) {
                    for (;;) {
                        ssize_t got = read(master, chunk, sizeof(chunk));
                        if (got > 0) {
                            if (bufferAppend(&toApp, chunk, (size_t)got) < 0) break;
                        } else {
                            break;
                        }
                    }
                }
            }
        }
        if (!masterOpen && !childDone) {
            pid_t done = waitpid(child, &childStatus, WNOHANG);
            if (done == child) childDone = 1;
        }
    }
    if (!childDone) {
        kill(child, SIGHUP);
        waitpid(child, &childStatus, 0);
    }
    while (toApp.offset < toApp.length) {
        ssize_t written = write(STDOUT_FILENO, toApp.data + toApp.offset,
                                toApp.length - toApp.offset);
        if (written > 0) {
            toApp.offset += (size_t)written;
        } else if (errno == EAGAIN || errno == EWOULDBLOCK) {
            struct pollfd out = {STDOUT_FILENO, POLLOUT, 0};
            poll(&out, 1, 1000);
        } else {
            break;
        }
    }
    close(master);
    free(toChild.data);
    free(toApp.data);
    if (WIFEXITED(childStatus)) return WEXITSTATUS(childStatus);
    if (WIFSIGNALED(childStatus)) return 128 + WTERMSIG(childStatus);
    return 1;
}
