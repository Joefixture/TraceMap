#include <jni.h>
#include <stdatomic.h>
static atomic_int generation;
JNIEXPORT void JNICALL Java_cn_tracemap_Main_setGeneration(JNIEnv *env, jclass cls, jint id){
    atomic_store(&generation,id);
}
#include <arpa/inet.h>
#include <errno.h>
#include <linux/errqueue.h>
#include <netinet/in.h>
#include <poll.h>
#include <stdbool.h>
#include <string.h>
#include <stdio.h>
#include <sys/socket.h>
#include <unistd.h>

static int wait_ready(struct pollfd *p,int budget,int id){
    while(budget>0 && atomic_load(&generation)==id){
        int slice=budget>50?50:budget;
        int ready=poll(p,1,slice);
        if(ready!=0 && !(ready<0 && errno==EINTR))return ready;
        budget-=slice;
    }
    return 0;
}
// Return an address only when the kernel identifies the router for this socket.
static bool icmp_response(int fd, struct in_addr target, char router[INET_ADDRSTRLEN], bool *arrived, bool *blocked) {
    union { struct cmsghdr align; unsigned char bytes[512]; } control;
    char data;
    struct iovec iov = {&data, 1};
    struct msghdr msg = {.msg_iov=&iov, .msg_iovlen=1, .msg_control=control.bytes,
                         .msg_controllen=sizeof(control.bytes)};
    if (recvmsg(fd, &msg, MSG_ERRQUEUE | MSG_DONTWAIT) < 0) return false;
    for (struct cmsghdr *c=CMSG_FIRSTHDR(&msg); c; c=CMSG_NXTHDR(&msg,c)) {
        if (c->cmsg_level != IPPROTO_IP || c->cmsg_type != IP_RECVERR ||
            c->cmsg_len < CMSG_LEN(sizeof(struct sock_extended_err)+sizeof(struct sockaddr_in))) continue;
        const struct sock_extended_err *e=(const void *)CMSG_DATA(c);
        if (e->ee_origin != SO_EE_ORIGIN_ICMP) continue;
        const struct sockaddr_in *src=(const void *)(e+1);
        if (src->sin_family != AF_INET || src->sin_addr.s_addr == 0) continue;
        *arrived = e->ee_type == 3 && e->ee_code == 3 && src->sin_addr.s_addr == target.s_addr;
        *blocked=e->ee_type==3 && (e->ee_code==0 || e->ee_code==1 || e->ee_code==9 || e->ee_code==10 || e->ee_code==13);
        if (*blocked || *arrived || (e->ee_type == 11 && e->ee_code == 0))
            return inet_ntop(AF_INET,&src->sin_addr,router,INET_ADDRSTRLEN)!=NULL;
    }
    return false;
}

JNIEXPORT jstring JNICALL Java_cn_tracemap_Main_tcp443(JNIEnv *env,jclass cls,jstring ip,jint ttl, jint id) {
    (void)cls;
    const char *answer="error";
    struct sockaddr_in dest={.sin_family=AF_INET,.sin_port=htons(443)};
    const char *address=(*env)->GetStringUTFChars(env,ip,NULL);
    if (!address) return NULL;
    int valid=inet_pton(AF_INET,address,&dest.sin_addr);
    (*env)->ReleaseStringUTFChars(env,ip,address);
    int fd=socket(AF_INET,SOCK_STREAM|SOCK_NONBLOCK|SOCK_CLOEXEC,IPPROTO_TCP);
    if (fd<0) return (*env)->NewStringUTF(env,answer);
    char router[INET_ADDRSTRLEN], report[sizeof("unreachable:")+INET_ADDRSTRLEN];
    bool port=false,blocked=false;
    int one=1;
    if (valid==1 && ttl>=1 && ttl<=30 && setsockopt(fd,IPPROTO_IP,IP_TTL,&ttl,sizeof(ttl))==0) {
        setsockopt(fd,IPPROTO_IP,IP_RECVERR,&one,sizeof(one));
        int error=0;
        if(connect(fd,(struct sockaddr *)&dest,sizeof(dest))!=0) error=errno;
        bool writable=(error==0);
        if(error==EINPROGRESS) {
            struct pollfd p={.fd=fd,.events=POLLOUT};
            int ready=wait_ready(&p,1800,id);
            writable=ready>0 && (p.revents&POLLOUT);
            socklen_t size=sizeof(error);
            if(ready<=0) error=ETIMEDOUT;
            else if(getsockopt(fd,SOL_SOCKET,SO_ERROR,&error,&size)<0) error=errno;
        }
        struct sockaddr_in peer;
        socklen_t peerSize=sizeof(peer);
        if(writable && !error && getpeername(fd,(struct sockaddr *)&peer,&peerSize)==0 &&
           peer.sin_addr.s_addr==dest.sin_addr.s_addr && peer.sin_port==dest.sin_port) answer="connected";
        else if(icmp_response(fd,dest.sin_addr,router,&port,&blocked)&&!port){
            if(blocked)snprintf(report,sizeof(report),"unreachable:%s",router);
            answer=blocked?report:router;
        }
        else if(error==ECONNREFUSED) answer="refused";
        else answer="unknown";
    }
    close(fd);
    return (*env)->NewStringUTF(env,answer);
}

JNIEXPORT jstring JNICALL Java_cn_tracemap_Main_udpHop(JNIEnv *env, jclass cls, jstring ip, jint ttl, jint id) {
    (void)cls;
    struct sockaddr_in dest = {.sin_family=AF_INET, .sin_port=htons(33434)};
    const char *address = (*env)->GetStringUTFChars(env, ip, NULL);
    if (!address) return NULL;
    int valid = inet_pton(AF_INET, address, &dest.sin_addr);
    (*env)->ReleaseStringUTFChars(env, ip, address);
    if (valid != 1 || ttl < 1 || ttl > 30) return (*env)->NewStringUTF(env, "error");

    int fd = socket(AF_INET, SOCK_DGRAM|SOCK_NONBLOCK|SOCK_CLOEXEC, IPPROTO_UDP);
    if (fd < 0) return (*env)->NewStringUTF(env, "error");
    const char *answer = "error";
    char router[INET_ADDRSTRLEN], report[sizeof("unreachable:")+INET_ADDRSTRLEN];
    int one = 1;
    if (setsockopt(fd, IPPROTO_IP, IP_TTL, &ttl, sizeof(ttl)) == 0 &&
        setsockopt(fd, IPPROTO_IP, IP_RECVERR, &one, sizeof(one)) == 0 &&
        connect(fd, (struct sockaddr *)&dest, sizeof(dest)) == 0 &&
        send(fd, "TraceMap", 8, 0) == 8) {
        struct pollfd p = {.fd=fd, .events=POLLIN};
        bool arrived = false, blocked=false;
        answer = "unknown";
        if (wait_ready(&p,1200,id) > 0 && (p.revents & POLLERR) &&
            icmp_response(fd, dest.sin_addr, router, &arrived,&blocked))
            {
                if(blocked)snprintf(report,sizeof(report),"unreachable:%s",router);
                answer = blocked?report:arrived ? "arrived" : router;
            }
    }
    close(fd);
    return (*env)->NewStringUTF(env, answer);
}
