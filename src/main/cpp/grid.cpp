#include <jni.h>
#include <android/bitmap.h>
#include <pthread.h>
#include <time.h>
extern "C" {
#include <libavformat/avformat.h>
#include <libavcodec/avcodec.h>
#include <libswscale/swscale.h>
}

static int64_t nowMs(){
    timespec t;
    clock_gettime(CLOCK_MONOTONIC,&t);
    return int64_t(t.tv_sec)*1000+t.tv_nsec/1000000;
}
struct Request {
    unsigned char *cancel;
    int64_t deadline;
    AVFormatContext *input=nullptr;
    AVPacket *pkt=nullptr;
    AVPacket *extra[2]={};
    AVCodecContext *decoder=nullptr;
    AVFrame *frame=nullptr;
    bool slot=false;
    static int busy;
    static pthread_mutex_t lock;
    static pthread_cond_t available;
    decltype(AVFormatContext::io_open) openInput=nullptr;
    static int openPreview(AVFormatContext *s,AVIOContext **pb,const char *url,int flags,AVDictionary **options){
        // Bound TCP read-ahead even on child HLS segments. Delegate to
        // libavformat so protocol restrictions and cancellation stay intact.
        auto *r=static_cast<Request*>(s->opaque);
        if(!r||!r->openInput)return AVERROR(EINVAL);
        if(options)av_dict_set(options,"recv_buffer_size","65536",0);
        return r->openInput(s,pb,url,flags,options);
    }
    static int interrupt(void* p){
        auto *r=static_cast<Request*>(p);
        return __atomic_load_n(r->cancel,__ATOMIC_ACQUIRE)||nowMs()>=r->deadline;
    }
    ~Request(){
        av_frame_free(&frame);
        avcodec_free_context(&decoder);
        av_packet_free(&pkt);
        for(auto &part:extra)av_packet_free(&part);
        releaseSlot();
        avformat_close_input(&input);
    }
    void releaseSlot(){
        if(!slot)return;
        pthread_mutex_lock(&lock);
        slot=false;--busy;
        pthread_cond_signal(&available);
        pthread_mutex_unlock(&lock);
    }
    bool acquire(int limit){
        pthread_mutex_lock(&lock);
        while(busy>=limit&&!interrupt(this)){
            timespec until;
            clock_gettime(CLOCK_REALTIME,&until);
            until.tv_nsec+=50000000;
            if(until.tv_nsec>=1000000000){++until.tv_sec;until.tv_nsec-=1000000000;}
            // Wake as soon as the decoder is free. The timeout only
            // checks cancellation when another decoder remains busy.
            pthread_cond_timedwait(&available,&lock,&until);
        }
        if(!interrupt(this)){++busy;slot=true;}
        pthread_mutex_unlock(&lock);
        return slot;
    }
    int convert(JNIEnv *env,jobject bitmap){
        AndroidBitmapInfo info;
        if(AndroidBitmap_getInfo(env,bitmap,&info)||info.format!=ANDROID_BITMAP_FORMAT_RGB_565)return -8;
        auto *scale=sws_getContext(frame->width,frame->height,(AVPixelFormat)frame->format,
            info.width,info.height,AV_PIX_FMT_RGB565LE,SWS_FAST_BILINEAR,nullptr,nullptr,nullptr);
        if(!scale)return -9;
        void *pixels=nullptr;
        int rows=0;
        if(!AndroidBitmap_lockPixels(env,bitmap,&pixels)){
            uint8_t *dst[4]={static_cast<uint8_t*>(pixels)};
            int pitch[4]={int(info.stride)};
            rows=sws_scale(scale,frame->data,frame->linesize,0,frame->height,dst,pitch);
            AndroidBitmap_unlockPixels(env,bitmap);
        }
        sws_free_context(&scale);
        return rows==int(info.height)?1:-10;
    }
    int grab(JNIEnv *env,const char* url,const char *ca,jobject bitmap,int limit,bool low,bool fast){
        input=avformat_alloc_context();
        if(!input)return -1;
        input->interrupt_callback={interrupt,this};
        if(fast&&input->io_open){
            openInput=input->io_open;
            input->opaque=this;
            input->io_open=openPreview;
        }
        AVDictionary *opts=nullptr;
        av_dict_set(&opts,"protocol_whitelist","http,https,tcp,tls,crypto,rtp,udp,httpproxy",0);
        av_dict_set(&opts,"tls_verify","1",0);
        av_dict_set(&opts,"ca_file",ca,0);
        av_dict_set(&opts,"rtsp_transport","tcp",0);
        av_dict_set(&opts,"rw_timeout","1800000",0);
        av_dict_set(&opts,"http_multiple","0",0);
        av_dict_set(&opts,"live_start_index","-2",0);
        av_dict_set(&opts,"probesize",fast?"65536":"262144",0);
        av_dict_set(&opts,"analyzeduration","180000",0);
        int ret=avformat_open_input(&input,url,nullptr,&opts);
        av_dict_free(&opts);
        if(ret<0)return -2;
        pkt=av_packet_alloc();
        if(!pkt)return -1;
        // Read compressed packets directly. Stream analysis would open extra decoders.
        int64_t bytes=0;
        int status=-7,attempts=0;
        for(int i=0;i<1600&&bytes<6*1024*1024&&!interrupt(this);i++){
            av_packet_unref(pkt);
            if(av_read_frame(input,pkt)<0)break;
            bytes+=pkt->size;
            auto *par=input->streams[pkt->stream_index]->codecpar;
            if(par->codec_type!=AVMEDIA_TYPE_VIDEO)continue;
            if(status==-7)status=-13;
            // A large P-frame on high bitrate video is not an IDR. Never hold
            // a decoder slot while looking for the first marked key packet.
            const bool avc=par->codec_id==AV_CODEC_ID_H264;
            const bool hevc=par->codec_id==AV_CODEC_ID_HEVC;
            if(!(pkt->flags&AV_PKT_FLAG_KEY)&&(fast||pkt->size<65000))continue;
            if(pkt->flags&AV_PKT_FLAG_CORRUPT)continue;
            const int stream=pkt->stream_index;
            // PAFF may split a picture over two packets. Collect both fields
            // on this connection before taking a scarce decoder slot. The
            // third packet is reserved for the compatibility path.
            const int want=fast&&!attempts?(hevc?1:avc?2:3):3;
            int count=1;
            for(int j=0;count<want&&j<32&&bytes<6*1024*1024&&!interrupt(this);++j){
                AVPacket *&next=extra[count-1];
                if(!next)next=av_packet_alloc();
                if(!next)return -1;
                av_packet_unref(next);
                if(av_read_frame(input,next)<0)break;
                bytes+=next->size;
                if(next->stream_index==stream&&!(next->flags&AV_PKT_FLAG_CORRUPT))++count;
            }
            if(!acquire(limit))return -3;
            auto *codec=avcodec_find_decoder(par->codec_id);
            if(!codec||codec->capabilities&AV_CODEC_CAP_HARDWARE)return -4;
            decoder=avcodec_alloc_context3(codec);
            frame=av_frame_alloc();
            if(!decoder||!frame||avcodec_parameters_to_context(decoder,par)<0)return -5;
            decoder->thread_count=1;
            decoder->max_pixels=low?2304LL*1296:4096LL*2304;
            decoder->skip_frame=AVDISCARD_NONREF;
            decoder->skip_loop_filter=AVDISCARD_ALL;
            decoder->flags|=AV_CODEC_FLAG_LOW_DELAY;
            if(avcodec_open2(decoder,codec,nullptr)<0)return -6;
            // Only drain after the pair, never between fields. If decoding
            // fails, scan the next keyframe on the same demuxer and deadline.
            for(int n=0;n<count&&!interrupt(this);++n){
                if(avcodec_send_packet(decoder,n?extra[n-1]:pkt)<0){status=-14;break;}
                status=-15;
                int got=avcodec_receive_frame(decoder,frame);
                if(got==AVERROR(EAGAIN)&&n+1==count){
                    avcodec_send_packet(decoder,nullptr);
                    got=avcodec_receive_frame(decoder,frame);
                }
                if(got==0){
                    if(!frame->decode_error_flags&&!interrupt(this))return convert(env,bitmap);
                    status=-16;break;
                }
                if(got!=AVERROR(EAGAIN))break;
            }
            av_frame_free(&frame);avcodec_free_context(&decoder);
            releaseSlot();
            for(auto *part:extra)if(part)av_packet_unref(part);
            if(++attempts>=2)break;
        }
        return status;
    }
};
int Request::busy=0;
pthread_mutex_t Request::lock=PTHREAD_MUTEX_INITIALIZER;
pthread_cond_t Request::available=PTHREAD_COND_INITIALIZER;
extern "C" JNIEXPORT jint JNICALL Java_tv_lanbo_GridService_grab(JNIEnv *env,jclass,jstring src,jstring ca,
    jobject bitmap,jobject flag,jint slots,jboolean low,jint timeout,jboolean fast){
    Request r{(unsigned char*)env->GetDirectBufferAddress(flag),nowMs()+timeout};
    if(!r.cancel||Request::interrupt(&r))return -1;
    const char *url=env->GetStringUTFChars(src,nullptr);
    if(!url)return -1;
    const char *pem=env->GetStringUTFChars(ca,nullptr);
    int result=pem?r.grab(env,url,pem,bitmap,slots,low,fast):-1;
    if(pem)env->ReleaseStringUTFChars(ca,pem);
    env->ReleaseStringUTFChars(src,url);
    return result;
}
