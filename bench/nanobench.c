// nanobench: time Cohere Transcribe Nano (CrispASR) on the phone.
// usage: nanobench MODEL THREADS a.wav [b.wav ...]   (16 kHz mono 16-bit PCM WAV)
// prints one line per clip: file \t audio_s \t ms \t text
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>
#include <stdint.h>

typedef struct crispasr_session crispasr_session;
typedef struct crispasr_session_result crispasr_session_result;
crispasr_session* crispasr_session_open(const char* model_path, int n_threads);
crispasr_session_result* crispasr_session_transcribe_lang(crispasr_session* s, const float* pcm, int n, const char* lang);
int crispasr_session_result_n_segments(crispasr_session_result* r);
const char* crispasr_session_result_segment_text(crispasr_session_result* r, int i);
void crispasr_session_result_free(crispasr_session_result* r);
void crispasr_session_close(crispasr_session* s);

static double now_ms(void) {
    struct timespec t; clock_gettime(CLOCK_MONOTONIC, &t);
    return t.tv_sec * 1000.0 + t.tv_nsec / 1e6;
}

static float* read_wav(const char* path, int* n) {
    FILE* f = fopen(path, "rb"); if (!f) return NULL;
    fseek(f, 0, SEEK_END); long size = ftell(f); fseek(f, 0, SEEK_SET);
    unsigned char* b = malloc(size); fread(b, 1, size, f); fclose(f);
    long p = 12, data = -1, len = 0;
    while (p + 8 <= size) {   // walk the chunks to "data"
        uint32_t cl = b[p+4] | b[p+5]<<8 | b[p+6]<<16 | (uint32_t)b[p+7]<<24;
        if (!memcmp(b + p, "data", 4)) { data = p + 8; len = cl; break; }
        p += 8 + cl + (cl & 1);
    }
    if (data < 0) { free(b); return NULL; }
    if (data + len > size) len = size - data;
    *n = (int)(len / 2);
    float* pcm = malloc(sizeof(float) * *n);
    for (int i = 0; i < *n; i++) pcm[i] = (int16_t)(b[data+2*i] | b[data+2*i+1]<<8) / 32768.0f;
    free(b); return pcm;
}

int main(int argc, char** argv) {
    if (argc < 4) { fprintf(stderr, "usage: nanobench MODEL THREADS wav...\n"); return 2; }
    double t0 = now_ms();
    crispasr_session* s = crispasr_session_open(argv[1], atoi(argv[2]));
    if (!s) { fprintf(stderr, "open failed\n"); return 1; }
    printf("LOAD\t%.0f ms\n", now_ms() - t0); fflush(stdout);
    for (int a = 3; a < argc; a++) {
        int n = 0; float* pcm = read_wav(argv[a], &n);
        if (!pcm) { printf("%s\tERR\tread\n", argv[a]); continue; }
        double t = now_ms();
        crispasr_session_result* r = crispasr_session_transcribe_lang(s, pcm, n, "en");
        double ms = now_ms() - t;
        printf("%s\t%.2f\t%.0f\t", argv[a], n / 16000.0, ms);
        if (r) {
            for (int i = 0; i < crispasr_session_result_n_segments(r); i++) printf("%s", crispasr_session_result_segment_text(r, i));
            crispasr_session_result_free(r);
        } else printf("(no result)");
        printf("\n"); fflush(stdout); free(pcm);
    }
    crispasr_session_close(s);
    return 0;
}
